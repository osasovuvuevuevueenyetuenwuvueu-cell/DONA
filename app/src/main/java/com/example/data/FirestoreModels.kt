package com.example.data

import com.google.firebase.Timestamp
import java.util.Date

// Profile document at users/{uid}
data class UserProfile(
    val email: String = "",
    val createdAt: Timestamp = Timestamp.now()
) {
    fun toMap(): Map<String, Any> {
        return mapOf(
            "email" to email,
            "createdAt" to createdAt
        )
    }
}

// Expense document at users/{uid}/expenses/{expenseId}
data class FirestoreExpense(
    val id: String = "",
    val amount: Double = 0.0,
    val category: String = "Other",
    val note: String = "",
    val paymentMethod: String = "cash", // "cash", "card", "other"
    val timestamp: Timestamp = Timestamp.now()
) {
    fun toMap(): Map<String, Any> {
        val map = mutableMapOf<String, Any>(
            "amount" to amount,
            "category" to category,
            "timestamp" to timestamp
        )
        if (note.isNotBlank()) {
            map["note"] = note
        }
        if (paymentMethod.isNotBlank()) {
            map["paymentMethod"] = paymentMethod
        }
        return map
    }

    companion object {
        fun fromMap(id: String, map: Map<String, Any?>): FirestoreExpense {
            val amount = when (val a = map["amount"]) {
                is Number -> a.toDouble()
                is String -> a.toDoubleOrNull() ?: 0.0
                else -> 0.0
            }
            val category = (map["category"] as? String) ?: "Other"
            val note = (map["note"] as? String) ?: ""
            val paymentMethod = (map["paymentMethod"] as? String) ?: "cash"
            val timestamp = when (val ts = map["timestamp"]) {
                is Timestamp -> ts
                is Date -> Timestamp(ts)
                is Long -> Timestamp(Date(ts))
                else -> Timestamp.now()
            }
            return FirestoreExpense(
                id = id,
                amount = amount,
                category = category,
                note = note,
                paymentMethod = paymentMethod,
                timestamp = timestamp
            )
        }
    }
}

// Expense categories
val FIXED_EXPENSE_CATEGORIES = listOf(
    "Food & Dining",
    "Groceries",
    "Transportation",
    "Bills & Utilities",
    "Shopping",
    "Entertainment",
    "Health & Fitness",
    "Personal Care",
    "Education",
    "Travel",
    "Other"
)

val FIXED_PAYMENT_METHODS = listOf("Cash", "GCash", "Maya", "BDO", "GoTyme", "Card", "Other")

val FIXED_MEAL_TYPES = listOf("breakfast", "lunch", "dinner", "snack")

// Meal document at users/{uid}/meals/{mealId}
data class FirestoreMeal(
    val id: String = "",
    val foodName: String = "",
    val mealType: String = "breakfast", // "breakfast", "lunch", "dinner", "snack"
    val calories: Double = 0.0,
    val proteinGrams: Double = 0.0,
    val carbsGrams: Double? = null,
    val fatGrams: Double? = null,
    val servingSize: String = "1 serving",
    val imageUrl: String? = null,
    val source: String = "manual", // "manual" or "ai_estimated"
    val timestamp: Timestamp = Timestamp.now()
) {
    fun toMap(): Map<String, Any> {
        val map = mutableMapOf<String, Any>(
            "foodName" to foodName,
            "mealType" to mealType,
            "calories" to calories,
            "proteinGrams" to proteinGrams,
            "servingSize" to servingSize,
            "source" to source,
            "timestamp" to timestamp
        )
        if (carbsGrams != null) {
            map["carbsGrams"] = carbsGrams
        }
        if (fatGrams != null) {
            map["fatGrams"] = fatGrams
        }
        if (!imageUrl.isNullOrBlank()) {
            map["imageUrl"] = imageUrl
        }
        return map
    }

    companion object {
        fun fromMap(id: String, map: Map<String, Any?>): FirestoreMeal {
            val foodName = (map["foodName"] as? String) ?: ""
            val mealType = (map["mealType"] as? String) ?: "breakfast"
            val calories = when (val c = map["calories"]) {
                is Number -> c.toDouble()
                is String -> c.toDoubleOrNull() ?: 0.0
                else -> 0.0
            }
            val proteinGrams = when (val p = map["proteinGrams"]) {
                is Number -> p.toDouble()
                is String -> p.toDoubleOrNull() ?: 0.0
                else -> 0.0
            }
            val carbsGrams = when (val c = map["carbsGrams"]) {
                is Number -> c.toDouble()
                is String -> c.toDoubleOrNull()
                else -> null
            }
            val fatGrams = when (val f = map["fatGrams"]) {
                is Number -> f.toDouble()
                is String -> f.toDoubleOrNull()
                else -> null
            }
            val servingSize = (map["servingSize"] as? String) ?: "1 serving"
            val imageUrl = map["imageUrl"] as? String
            val source = (map["source"] as? String) ?: "manual"
            val timestamp = when (val ts = map["timestamp"]) {
                is Timestamp -> ts
                is Date -> Timestamp(ts)
                is Long -> Timestamp(Date(ts))
                else -> Timestamp.now()
            }
            return FirestoreMeal(
                id = id,
                foodName = foodName,
                mealType = mealType,
                calories = calories,
                proteinGrams = proteinGrams,
                carbsGrams = carbsGrams,
                fatGrams = fatGrams,
                servingSize = servingSize,
                imageUrl = imageUrl,
                source = source,
                timestamp = timestamp
            )
        }
    }
}
