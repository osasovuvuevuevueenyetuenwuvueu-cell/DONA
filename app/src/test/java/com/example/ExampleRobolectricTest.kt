package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ui.ModernVoiceSelector
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Dona", appName)
  }

  @Test
  fun `conversational money formatting for speech`() {
    val input1 = "You spent ₱50.00 on snacks."
    val output1 = ModernVoiceSelector.cleanTextForSpeech(input1)
    assertEquals("You spent 50 pesos on snacks.", output1)

    val input2 = "Your total is ₱1,250.50 today."
    val output2 = ModernVoiceSelector.cleanTextForSpeech(input2)
    assertEquals("Your total is 1250 pesos and 50 centavos today.", output2)

    val input3 = "Cost was ₱1."
    val output3 = ModernVoiceSelector.cleanTextForSpeech(input3)
    assertEquals("Cost was 1 peso.", output3)

    val input4 = "Logged PHP 300 for groceries."
    val output4 = ModernVoiceSelector.cleanTextForSpeech(input4)
    assertEquals("Logged 300 pesos for groceries.", output4)
  }
}
