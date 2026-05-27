package io.nexure.discount

import com.mongodb.kotlin.client.coroutine.MongoClient
import io.nexure.discount.model.Product
import io.nexure.discount.repository.ProductRepository
import io.nexure.discount.service.ProductService
import kotlinx.coroutines.runBlocking
import org.testcontainers.containers.MongoDBContainer
import org.testcontainers.utility.DockerImageName
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Edge case tests for VAT calculations and country handling
 */
class VatEdgeCasesTests {
    
    companion object {
        private val mongoContainer = MongoDBContainer(DockerImageName.parse("mongo:7.0"))
        private lateinit var mongoClient: MongoClient
        
        init {
            mongoContainer.start()
            mongoClient = MongoClient.create(mongoContainer.connectionString)
        }
    }
    
    private lateinit var repository: ProductRepository
    private lateinit var service: ProductService
    
    @BeforeTest
    fun setup() = runBlocking {
        repository = ProductRepository(mongoClient, "testdb_${System.currentTimeMillis()}")
        service = ProductService(repository)
        repository.init()
    }
    
    @AfterTest
    fun tearDown() = runBlocking {
        repository.deleteAll()
    }
    
    @Test
    fun `should handle multiple products in same country`() = runBlocking {
        repository.save(Product("s1", "Item1", 100.0, "Sweden", emptyList()))
        repository.save(Product("s2", "Item2", 200.0, "Sweden", emptyList()))
        repository.save(Product("s3", "Item3", 300.0, "Sweden", emptyList()))
        
        val products = service.getProductsByCountry("Sweden")
        
        assertEquals(3, products.size)
        products.forEach { product ->
            assertEquals("Sweden", product.country)
            // All should have 25% VAT
            val expectedPrice = product.basePrice * 1.25
            assertEquals(expectedPrice, product.finalPrice, 0.01)
        }
    }
    
    @Test
    fun `should handle products across all known countries`() = runBlocking {
        repository.save(Product("s1", "Swedish Item", 100.0, "Sweden", emptyList()))
        repository.save(Product("g1", "German Item", 100.0, "Germany", emptyList()))
        repository.save(Product("f1", "French Item", 100.0, "France", emptyList()))
        
        val sweden = service.getProductsByCountry("Sweden")
        val germany = service.getProductsByCountry("Germany")
        val france = service.getProductsByCountry("France")
        
        assertEquals(125.0, sweden[0].finalPrice, 0.01, "Sweden should have 25% VAT")
        assertEquals(119.0, germany[0].finalPrice, 0.01, "Germany should have 19% VAT")
        assertEquals(120.0, france[0].finalPrice, 0.01, "France should have 20% VAT")
    }
    
    @Test
    fun `should handle case sensitive country names`() = runBlocking {
        repository.save(Product("s1", "Item", 100.0, "Sweden", emptyList()))
        repository.save(Product("s2", "Item", 100.0, "sweden", emptyList()))
        repository.save(Product("s3", "Item", 100.0, "SWEDEN", emptyList()))
        
        val upperCase = service.getProductsByCountry("Sweden")
        val lowerCase = service.getProductsByCountry("sweden")
        val allCaps = service.getProductsByCountry("SWEDEN")
        
        assertEquals(1, upperCase.size, "Should only find exact case match")
        assertEquals(1, lowerCase.size, "Should only find exact case match")
        assertEquals(1, allCaps.size, "Should only find exact case match")
        
        // Sweden (capital S) has VAT, others don't
        assertEquals(125.0, upperCase[0].finalPrice, 0.01)
        assertEquals(100.0, lowerCase[0].finalPrice, 0.01)
        assertEquals(100.0, allCaps[0].finalPrice, 0.01)
    }
    
    @Test
    fun `should handle unknown countries with zero VAT`() = runBlocking {
        val unknownCountries = listOf("USA", "Canada", "Japan", "Australia", "Brazil")
        
        unknownCountries.forEachIndexed { index, country ->
            repository.save(Product("p$index", "Item", 100.0, country, emptyList()))
        }
        
        unknownCountries.forEach { country ->
            val products = service.getProductsByCountry(country)
            assertEquals(1, products.size)
            assertEquals(100.0, products[0].finalPrice, 0.01,
                "$country should have 0% VAT (unknown country)")
        }
    }
    
    @Test
    fun `should handle empty country name`() = runBlocking {
        repository.save(Product("empty", "Item", 100.0, "", emptyList()))
        
        val products = service.getProductsByCountry("")
        
        assertEquals(1, products.size)
        assertEquals(100.0, products[0].finalPrice, 0.01,
            "Empty country should have 0% VAT")
    }
    
    @Test
    fun `should handle country with special characters`() = runBlocking {
        repository.save(Product("special1", "Item", 100.0, "Côte d'Ivoire", emptyList()))
        repository.save(Product("special2", "Item", 100.0, "São Tomé", emptyList()))
        
        val products1 = service.getProductsByCountry("Côte d'Ivoire")
        val products2 = service.getProductsByCountry("São Tomé")
        
        assertEquals(1, products1.size)
        assertEquals(1, products2.size)
        assertEquals(100.0, products1[0].finalPrice, 0.01)
        assertEquals(100.0, products2[0].finalPrice, 0.01)
    }
    
    @Test
    fun `should handle very long country names`() = runBlocking {
        val longCountry = "A".repeat(255)
        repository.save(Product("long", "Item", 100.0, longCountry, emptyList()))
        
        val products = service.getProductsByCountry(longCountry)
        
        assertEquals(1, products.size)
        assertEquals(longCountry, products[0].country)
    }
    
    @Test
    fun `should return empty list for non-existent country`() = runBlocking {
        repository.save(Product("s1", "Item", 100.0, "Sweden", emptyList()))
        
        val products = service.getProductsByCountry("Atlantis")
        
        assertTrue(products.isEmpty(), "Should return empty list for non-existent country")
    }
    
    @Test
    fun `should handle country names with whitespace`() = runBlocking {
        repository.save(Product("ws1", "Item", 100.0, " Sweden", emptyList()))
        repository.save(Product("ws2", "Item", 100.0, "Sweden ", emptyList()))
        repository.save(Product("ws3", "Item", 100.0, " Sweden ", emptyList()))
        
        val leading = service.getProductsByCountry(" Sweden")
        val trailing = service.getProductsByCountry("Sweden ")
        val both = service.getProductsByCountry(" Sweden ")
        
        assertEquals(1, leading.size)
        assertEquals(1, trailing.size)
        assertEquals(1, both.size)
        
        // None should have VAT since they don't match exactly
        assertEquals(100.0, leading[0].finalPrice, 0.01)
        assertEquals(100.0, trailing[0].finalPrice, 0.01)
        assertEquals(100.0, both[0].finalPrice, 0.01)
    }
}
