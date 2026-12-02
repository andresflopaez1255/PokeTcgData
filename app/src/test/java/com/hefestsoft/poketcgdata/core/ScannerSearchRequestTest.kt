package com.hefestsoft.poketcgdata.core

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class ScannerSearchRequestTest {
    @Test fun sendsCompleteCodeToGeneralSearch() = runBlocking {
        var path = ""
        var name: String? = null
        var encodedQuery = ""
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val request = chain.request()
            path = request.url.encodedPath
            name = request.url.queryParameter("name")
            encodedQuery = request.url.encodedQuery.orEmpty()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"status":"200","message":"ok","data":[{"id":"set-4","localID":"4","code":"004/128","name":"Card","image":"","rarity":"Common","category":"Pokemon","set":{"id":"set","name":"Set","symbol":"","total":128}}]}""".toResponseBody("application/json".toMediaType()))
                .build()
        }).build()
        val api = Retrofit.Builder().baseUrl("http://localhost/").client(client)
            .addConverterFactory(GsonConverterFactory.create()).build().create(CardsApi::class.java)

        val result = api.searchCards("004/128", null, null, null, null, 1, 25)

        assertEquals("/searchs/cards", path)
        assertEquals("004/128", name)
        assertTrue(encodedQuery.contains("name=004%2F128"))
        assertEquals("004/128", result.data.single().code)
    }
}
