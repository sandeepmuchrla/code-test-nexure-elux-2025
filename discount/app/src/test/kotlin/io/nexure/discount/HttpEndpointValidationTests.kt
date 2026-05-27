package io.nexure.discount

import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.testApplication
import io.nexure.discount.model.ApplyDiscountRequest
import io.nexure.discount.model.Product
import io.nexure.discount.model.ProductResponse
import kotlinx.serialization.json.Json
import org.testcontainers.containers.MongoDBContainer
import org.testcontainers.utility.DockerImageName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * HTTP endpoint validation and edge case tests
 */
class HttpEndpointValidationTests {
    
    companion object {
        private val mongoContainer = MongoDBContainer(DockerImageName.parse("mongo:7.0"))
        
        init {
            mongoContainer.start()
        }
    }
    
    @Test
    fun `should handle empty country parameter`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val response = client.get("/products?country=")
        
        assertEquals(HttpStatusCode.OK, response.status)
    }
    
    @Test
    fun `should handle very long country name in query`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }
        
        val longCountry = "A".repeat(1000)
        val response = client.get("/products?country=$longCountry")
        
        assertEquals(HttpStatusCode.OK, response.status)
        val products = response.body<List<ProductResponse>>()
        assertTrue(products.isEmpty())
    }
    
    @Test
    fun `should handle special characters in country parameter`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }
        
        val specialCountries = listOf(
            "Côte d'Ivoire",
            "São Tomé",
            "中国",
            "Россия"
        )
        
        specialCountries.forEach { country ->
            val response = client.get("/products?country=$country")
            assertEquals(HttpStatusCode.OK, response.status)
        }
    }
    
    @Test
    fun `should handle multiple query parameters`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }
        
        val response = client.get("/products?country=Sweden&extra=param&another=value")
        
        assertEquals(HttpStatusCode.OK, response.status)
    }
    
    @Test
    fun `should handle very long product ID in discount endpoint`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }
        
        val longId = "A".repeat(500)
        val response = client.put("/products/$longId/discount") {
            contentType(ContentType.Application.Json)
            setBody(ApplyDiscountRequest("TEST", 10.0))
        }
        
        assertEquals(HttpStatusCode.NotFound, response.status)
    }
    
    @Test
    fun `should handle special characters in product ID`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }
        
        val specialIds = listOf(
            "prod-123",
            "prod_456",
            "prod.789",
            "prod@special",
            "prod#hash"
        )
        
        specialIds.forEach { id ->
            val response = client.put("/products/$id/discount") {
                contentType(ContentType.Application.Json)
                setBody(ApplyDiscountRequest("TEST", 10.0))
            }
            
            assertEquals(HttpStatusCode.NotFound, response.status,
                "Should handle special ID: $id")
        }
    }
    
    @Test
    fun `should handle empty discount ID`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }
        
        val response = client.put("/products/test-id/discount") {
            contentType(ContentType.Application.Json)
            setBody(ApplyDiscountRequest("", 10.0))
        }
        
        assertEquals(HttpStatusCode.NotFound, response.status)
    }
    
    @Test
    fun `should handle zero discount percentage`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }
        
        val response = client.put("/products/test-id/discount") {
            contentType(ContentType.Application.Json)
            setBody(ApplyDiscountRequest("ZERO", 0.0))
        }
        
        assertEquals(HttpStatusCode.NotFound, response.status)
    }
    
    @Test
    fun `should handle negative discount percentage`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }
        
        val response = client.put("/products/test-id/discount") {
            contentType(ContentType.Application.Json)
            setBody(ApplyDiscountRequest("NEGATIVE", -10.0))
        }
        
        assertEquals(HttpStatusCode.NotFound, response.status)
    }
    
    @Test
    fun `should handle very large discount percentage`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }
        
        val response = client.put("/products/test-id/discount") {
            contentType(ContentType.Application.Json)
            setBody(ApplyDiscountRequest("HUGE", 999999.0))
        }
        
        assertEquals(HttpStatusCode.NotFound, response.status)
    }
    
    @Test
    fun `should handle malformed JSON in request body`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val response = client.put("/products/test-id/discount") {
            contentType(ContentType.Application.Json)
            setBody("{invalid json")
        }
        
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }
    
    @Test
    fun `should handle missing fields in JSON request`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val response = client.put("/products/test-id/discount") {
            contentType(ContentType.Application.Json)
            setBody("{\"discountId\": \"TEST\"}")
        }
        
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }
    
    @Test
    fun `should handle extra fields in JSON request`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }
        
        val response = client.put("/products/test-id/discount") {
            contentType(ContentType.Application.Json)
            setBody("""{"discountId": "TEST", "percent": 10.0, "extra": "field"}""")
        }
        
        // Serializer rejects extra fields with 400 Bad Request
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }
    
    @Test
    fun `should handle URL encoded country names`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }
        
        val response = client.get("/products?country=C%C3%B4te%20d%27Ivoire")
        
        assertEquals(HttpStatusCode.OK, response.status)
    }
    
    @Test
    fun `should return proper content type for JSON responses`() = testApplication {
        environment {
            config = MapApplicationConfig("mongodb.uri" to mongoContainer.connectionString)
        }
        application {
            module()
        }
        
        val client = createClient {
            install(ContentNegotiation) {
                json()
            }
        }
        
        val response = client.get("/products?country=Sweden")
        
        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(response.contentType().toString().contains("application/json"))
    }
}
