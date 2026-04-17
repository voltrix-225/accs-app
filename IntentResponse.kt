package com.example.accs_android.model

data class IntentResponse(
    val action: String,
    val parameters: Map<String, Any> ,
    val confidence: Double ,
    val requires_input: Boolean = false,
    val missing_fields: List<String> = emptyList(),
    val requires_confirmation: Boolean = false
)