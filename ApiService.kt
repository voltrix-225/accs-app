package com.example.accs_android.network

import com.example.accs_android.model.UserInput
import com.example.accs_android.model.IntentResponse
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.Response

interface ApiService {

    @POST("parse-intent")
    suspend fun parseIntent(
        @Body input: UserInput
    ): IntentResponse


    @POST("/summarize-notifications")
    suspend fun summarizeNotifications(
        @Body body: Map<String, String>
    ): Map<String, String>
}
