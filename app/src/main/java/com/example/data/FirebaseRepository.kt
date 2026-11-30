package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID

class FirebaseRepository(private val context: Context) {

    private val tag = "FirebaseRepository"
    private var auth: FirebaseAuth? = null
    private var firestore: FirebaseFirestore? = null
    private var storage: FirebaseStorage? = null
    private var isCloudAuthAvailable = false

    private val _currentUserState = MutableStateFlow<FirebaseUser?>(null)
    val currentUserState: StateFlow<FirebaseUser?> = _currentUserState.asStateFlow()

    private val _isFirebaseReady = MutableStateFlow(false)
    val isFirebaseReady: StateFlow<Boolean> = _isFirebaseReady.asStateFlow()

    private val _initializationError = MutableStateFlow<String?>(null)
    val initializationError: StateFlow<String?> = _initializationError.asStateFlow()

    init {
        initializeFirebase()
    }

    private fun initializeFirebase() {
        try {
            var app: FirebaseApp? = if (FirebaseApp.getApps(context).isNotEmpty()) {
                isCloudAuthAvailable = true
                FirebaseApp.getInstance()
            } else {
                try {
                    val defaultApp = FirebaseApp.initializeApp(context)
                    if (defaultApp != null) {
                        isCloudAuthAvailable = true
                    }
                    defaultApp
                } catch (e: Exception) {
                    Log.w(tag, "Default initializeApp without google-services.json: ${e.message}")
                    null
                }
            }

            if (app == null && FirebaseApp.getApps(context).isEmpty()) {
                try {
                    // Check if a real custom Firebase API key is present
                    val customKey = BuildConfig.GEMINI_API_KEY
                    val hasRealKey = customKey.isNotBlank() && customKey.startsWith("AIzaSy") && customKey.length > 30
                    if (hasRealKey) {
                        isCloudAuthAvailable = true
                    }
                    val apiKey = if (hasRealKey) customKey else "AIzaSyAlHswYRlNnbZjpYTNDZacmBHGeMvn_rno"
                    val fallbackOptions = FirebaseOptions.Builder()
                        .setApplicationId("1:183474727128:android:857767c330049103f28fad")
                        .setApiKey(apiKey)
                        .setProjectId("weallth-and-health")
                        .setStorageBucket("weallth-and-health.firebasestorage.app")
                        .build()
                    app = FirebaseApp.initializeApp(context, fallbackOptions)
                } catch (e: Exception) {
                    Log.w(tag, "Programmatic initializeApp: ${e.message}")
                }
            }

            if (app == null && FirebaseApp.getApps(context).isNotEmpty()) {
                app = FirebaseApp.getInstance()
            }

            if (app != null) {
                val apiKey = app.options.apiKey
                val isDummyKey = apiKey.contains("DummyKey", ignoreCase = true) ||
                                 apiKey.contains("AIzaSyDummy", ignoreCase = true) ||
                                 apiKey.length < 20
                isCloudAuthAvailable = !isDummyKey

                auth = if (isCloudAuthAvailable) {
                    try {
                        FirebaseAuth.getInstance(app)
                    } catch (ae: Exception) {
                        Log.w(tag, "FirebaseAuth init failed: ${ae.message}")
                        null
                    }
                } else {
                    null
                }

                firestore = try {
                    FirebaseFirestore.getInstance(app)
                } catch (fe: Exception) {
                    Log.w(tag, "FirebaseFirestore init failed: ${fe.message}")
                    null
                }

                storage = try {
                    FirebaseStorage.getInstance(app)
                } catch (se: Exception) {
                    Log.w(tag, "FirebaseStorage initialization warning: ${se.message}")
                    null
                }

                _currentUserState.value = auth?.currentUser
                auth?.addAuthStateListener { firebaseAuth ->
                    _currentUserState.value = firebaseAuth.currentUser
                }
                _isFirebaseReady.value = auth != null || firestore != null
            } else {
                _initializationError.value = "Firebase could not be initialized."
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to initialize Firebase: ${e.message}", e)
            _initializationError.value = e.message ?: "Failed to initialize Firebase"
        }
    }

    val currentUid: String?
        get() = auth?.currentUser?.uid

    val currentEmail: String?
        get() = auth?.currentUser?.email

    // --- Authentication ---

    suspend fun signUp(email: String, password: String): Result<FirebaseUser> = withContext(Dispatchers.IO) {
        val authInstance = auth
        if (authInstance == null || !isCloudAuthAvailable) {
            return@withContext Result.failure(
                IllegalStateException("Firebase cloud auth not configured - using local secure authentication")
            )
        }
        try {
            val result = authInstance.createUserWithEmailAndPassword(email.trim(), password).await()
            val user = result.user ?: throw IllegalStateException("Sign up succeeded but user is null.")

            // Create users/{uid} profile document
            val db = firestore
            if (db != null) {
                try {
                    val profile = UserProfile(email = email.trim(), createdAt = Timestamp.now())
                    db.collection("users").document(user.uid).set(profile.toMap()).await()
                } catch (pe: Exception) {
                    Log.w(tag, "Created user but could not write profile doc immediately: ${pe.message}")
                }
            }

            _currentUserState.value = user
            Result.success(user)
        } catch (e: Exception) {
            Log.w(tag, "Sign up error: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun logIn(email: String, password: String): Result<FirebaseUser> = withContext(Dispatchers.IO) {
        val authInstance = auth
        if (authInstance == null || !isCloudAuthAvailable) {
            return@withContext Result.failure(
                IllegalStateException("Firebase cloud auth not configured - using local secure authentication")
            )
        }
        try {
            val result = authInstance.signInWithEmailAndPassword(email.trim(), password).await()
            val user = result.user ?: throw IllegalStateException("Login succeeded but user is null.")
            _currentUserState.value = user
            Result.success(user)
        } catch (e: Exception) {
            Log.w(tag, "Login error: ${e.message}")
            Result.failure(e)
        }
    }

    fun logOut() {
        auth?.signOut()
        _currentUserState.value = null
    }

    suspend fun saveUserAccountMetadata(
        username: String,
        displayName: String,
        passwordHash: String,
        salt: String
    ): Boolean = withContext(Dispatchers.IO) {
        val db = firestore ?: return@withContext false
        try {
            val clean = username.trim().lowercase()
            val sanitized = clean.substringBefore("@").filter { it.isLetterOrDigit() || it == '_' }.ifBlank { "user" }
            val docId = "user_$sanitized"
            val data = mapOf(
                "username" to sanitized,
                "email" to clean,
                "displayName" to displayName,
                "passwordHash" to passwordHash,
                "salt" to salt,
                "updatedAt" to Timestamp.now()
            )
            db.collection("users").document(docId).set(data).await()
            true
        } catch (e: Exception) {
            Log.e(tag, "saveUserAccountMetadata error: ${e.message}", e)
            false
        }
    }

    suspend fun getUserAccountMetadata(username: String): Map<String, Any>? = withContext(Dispatchers.IO) {
        val db = firestore ?: return@withContext null
        try {
            val clean = username.trim().lowercase()
            val sanitized = clean.substringBefore("@").filter { it.isLetterOrDigit() || it == '_' }.ifBlank { "user" }
            val candidates = listOf("user_$sanitized", "user_$clean", sanitized, clean).distinct()
            for (candidateId in candidates) {
                if (candidateId.isNotBlank()) {
                    val doc = db.collection("users").document(candidateId).get().await()
                    if (doc.exists() && doc.data != null) {
                        return@withContext doc.data
                    }
                }
            }

            // Fallback query if stored under different document ID
            val queryByUsername = db.collection("users")
                .whereEqualTo("username", sanitized)
                .limit(1)
                .get()
                .await()
            if (!queryByUsername.isEmpty) {
                return@withContext queryByUsername.documents[0].data
            }

            val queryByEmail = db.collection("users")
                .whereEqualTo("email", clean)
                .limit(1)
                .get()
                .await()
            if (!queryByEmail.isEmpty) {
                return@withContext queryByEmail.documents[0].data
            }

            null
        } catch (e: Exception) {
            Log.e(tag, "getUserAccountMetadata error: ${e.message}", e)
            null
        }
    }

    // --- Firestore Expenses (users/{uid}/expenses) ---

    fun observeExpenses(uid: String): Flow<List<FirestoreExpense>> = callbackFlow {
        val db = firestore
        if (db == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val registration = db.collection("users")
            .document(uid)
            .collection("expenses")
            .orderBy("timestamp", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.e(tag, "Observe expenses error: ${error.message}", error)
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    val items = snapshot.documents.mapNotNull { doc ->
                        doc.data?.let { data ->
                            FirestoreExpense.fromMap(doc.id, data)
                        }
                    }
                    trySend(items)
                }
            }

        awaitClose {
            registration.remove()
        }
    }

    suspend fun getExpensesOnce(uid: String): List<FirestoreExpense> = withContext(Dispatchers.IO) {
        val db = firestore ?: return@withContext emptyList()
        try {
            val snapshot = db.collection("users")
                .document(uid)
                .collection("expenses")
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .get()
                .await()
            snapshot.documents.mapNotNull { doc ->
                doc.data?.let { data -> FirestoreExpense.fromMap(doc.id, data) }
            }
        } catch (e: Exception) {
            Log.e(tag, "getExpensesOnce error: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun getMealsOnce(uid: String): List<FirestoreMeal> = withContext(Dispatchers.IO) {
        val db = firestore ?: return@withContext emptyList()
        try {
            val snapshot = db.collection("users")
                .document(uid)
                .collection("meals")
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .get()
                .await()
            snapshot.documents.mapNotNull { doc ->
                doc.data?.let { data -> FirestoreMeal.fromMap(doc.id, data) }
            }
        } catch (e: Exception) {
            Log.e(tag, "getMealsOnce error: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun addExpense(uid: String, expense: FirestoreExpense): Result<String> = withContext(Dispatchers.IO) {
        val db = firestore ?: return@withContext Result.failure(
            IllegalStateException("Firestore is not available.")
        )
        try {
            val docRef = db.collection("users")
                .document(uid)
                .collection("expenses")
                .document()
            docRef.set(expense.toMap()).await()
            Result.success(docRef.id)
        } catch (e: Exception) {
            Log.e(tag, "Add expense error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun deleteExpense(uid: String, expenseId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val db = firestore ?: return@withContext Result.failure(
            IllegalStateException("Firestore is not available.")
        )
        try {
            db.collection("users")
                .document(uid)
                .collection("expenses")
                .document(expenseId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(tag, "Delete expense error: ${e.message}", e)
            Result.failure(e)
        }
    }

    // --- Firestore Meals (users/{uid}/meals) ---

    fun observeMeals(uid: String): Flow<List<FirestoreMeal>> = callbackFlow {
        val db = firestore
        if (db == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val registration = db.collection("users")
            .document(uid)
            .collection("meals")
            .orderBy("timestamp", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.e(tag, "Observe meals error: ${error.message}", error)
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    val items = snapshot.documents.mapNotNull { doc ->
                        doc.data?.let { data ->
                            FirestoreMeal.fromMap(doc.id, data)
                        }
                    }
                    trySend(items)
                }
            }

        awaitClose {
            registration.remove()
        }
    }

    suspend fun addMeal(
        uid: String,
        meal: FirestoreMeal,
        imageBitmap: Bitmap?
    ): Result<String> = withContext(Dispatchers.IO) {
        val db = firestore ?: return@withContext Result.failure(
            IllegalStateException("Firestore is not available.")
        )
        try {
            val mealDocRef = db.collection("users")
                .document(uid)
                .collection("meals")
                .document()
            val mealId = mealDocRef.id

            var finalImageUrl = meal.imageUrl
            if (imageBitmap != null) {
                var uploaded = false
                if (storage != null) {
                    try {
                        val storageRef = storage!!.reference.child("users/$uid/meals/$mealId.jpg")
                        val baos = ByteArrayOutputStream()
                        imageBitmap.compress(Bitmap.CompressFormat.JPEG, 85, baos)
                        val bytes = baos.toByteArray()
                        storageRef.putBytes(bytes).await()
                        finalImageUrl = storageRef.downloadUrl.await().toString()
                        uploaded = true
                    } catch (se: Exception) {
                        Log.w(tag, "Photo storage upload failed, falling back to data URL: ${se.message}")
                    }
                }
                if (!uploaded && finalImageUrl.isNullOrBlank()) {
                    try {
                        val baos = ByteArrayOutputStream()
                        val scaled = if (imageBitmap.width > 500 || imageBitmap.height > 500) {
                            val maxDim = maxOf(imageBitmap.width, imageBitmap.height)
                            val scale = 500f / maxDim
                            Bitmap.createScaledBitmap(imageBitmap, (imageBitmap.width * scale).toInt(), (imageBitmap.height * scale).toInt(), true)
                        } else {
                            imageBitmap
                        }
                        scaled.compress(Bitmap.CompressFormat.JPEG, 75, baos)
                        val base64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                        finalImageUrl = "data:image/jpeg;base64,$base64"
                    } catch (e: Exception) {
                        Log.w(tag, "Base64 image encoding failed: ${e.message}")
                    }
                }
            }

            val mealToSave = meal.copy(id = mealId, imageUrl = finalImageUrl)
            mealDocRef.set(mealToSave.toMap()).await()
            Result.success(mealId)
        } catch (e: Exception) {
            Log.e(tag, "Add meal error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun deleteMeal(uid: String, mealId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val db = firestore ?: return@withContext Result.failure(
            IllegalStateException("Firestore is not available.")
        )
        try {
            db.collection("users")
                .document(uid)
                .collection("meals")
                .document(mealId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(tag, "Delete meal error: ${e.message}", e)
            Result.failure(e)
        }
    }
}
