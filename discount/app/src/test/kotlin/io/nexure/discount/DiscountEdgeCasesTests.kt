package io.nexure.discount

import com.mongodb.kotlin.client.coroutine.MongoClient
import io.nexure.discount.model.Discount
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
import kotlin.test.assertNotNull

/**
 * Edge case tests for discount calculations
 */
class DiscountEdgeCasesTests {
    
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
    fun `should handle 0 percent discount correctly`() = runBlocking {
        repository.save(
            Product(
                id = "prod-zero",
                name = "Item",
                basePrice = 100.0,
                country = "Sweden",
                discounts = emptyList()
            )
        )
        
        val result = service.applyDiscount("prod-zero", Discount("ZERO", 0.0))
        
        assertNotNull(result)
        assertEquals(1, result.discounts.size)
        // Expected: 100 * (1 - 0) * (1 + 0.25) = 125.0
        assertEquals(125.0, result.finalPrice, 0.01,
            "0% discount should not affect the price")
    }
    
    @Test
    fun `should handle 100 percent discount correctly`() = runBlocking {
        repository.save(
            Product(
                id = "prod-free",
                name = "Item",
                basePrice = 100.0,
                country = "Sweden",
                discounts = emptyList()
            )
        )
        
        val result = service.applyDiscount("prod-free", Discount("FREE100", 100.0))
        
        assertNotNull(result)
        assertEquals(1, result.discounts.size)
        // Expected: 100 * (1 - 1.0) * (1 + 0.25) = 0.0
        assertEquals(0.0, result.finalPrice, 0.01,
            "100% discount should make product free")
    }
    
    @Test
    fun `should handle very small discount percentages`() = runBlocking {
        repository.save(
            Product(
                id = "prod-tiny",
                name = "Item",
                basePrice = 1000.0,
                country = "Germany",
                discounts = emptyList()
            )
        )
        
        val result = service.applyDiscount("prod-tiny", Discount("TINY", 0.01))
        
        assertNotNull(result)
        // Expected: 1000 * (1 - 0.0001) * (1 + 0.19) = 1189.881
        assertEquals(1189.881, result.finalPrice, 0.01,
            "Very small discount should be calculated precisely")
    }
    
    @Test
    fun `should handle multiple 100 percent discounts`() = runBlocking {
        repository.save(
            Product(
                id = "prod-multi-free",
                name = "Item",
                basePrice = 100.0,
                country = "France",
                discounts = listOf(
                    Discount("HALF", 50.0),
                    Discount("HALF_AGAIN", 50.0)
                )
            )
        )
        
        val products = service.getProductsByCountry("France")
        
        assertEquals(1, products.size)
        // Expected: 100 * (1 - 0.5) * (1 - 0.5) * (1 + 0.20) = 100 * 0.5 * 0.5 * 1.2 = 30.0
        assertEquals(30.0, products[0].finalPrice, 0.01,
            "Two 50% discounts should result in 75% total discount (multiplicative)")
    }
    
    @Test
    fun `should handle product with very high base price`() = runBlocking {
        repository.save(
            Product(
                id = "prod-expensive",
                name = "Luxury Item",
                basePrice = 999999.99,
                country = "Sweden",
                discounts = listOf(Discount("VIP10", 10.0))
            )
        )
        
        val products = service.getProductsByCountry("Sweden")
        
        assertEquals(1, products.size)
        // Expected: 999999.99 * 0.9 * 1.25 = 1124999.9875
        assertEquals(1124999.99, products[0].finalPrice, 0.01,
            "Should handle large numbers correctly")
    }
    
    @Test
    fun `should handle product with very low base price`() = runBlocking {
        repository.save(
            Product(
                id = "prod-cheap",
                name = "Penny Item",
                basePrice = 0.01,
                country = "Germany",
                discounts = listOf(Discount("SMALL5", 5.0))
            )
        )
        
        val products = service.getProductsByCountry("Germany")
        
        assertEquals(1, products.size)
        // Expected: 0.01 * 0.95 * 1.19 = 0.011305
        assertEquals(0.011305, products[0].finalPrice, 0.00001,
            "Should handle very small prices with precision")
    }
    
    @Test
    fun `should handle many small discounts`() = runBlocking {
        val discounts = (1..10).map { Discount("DISCOUNT$it", 1.0) }
        
        repository.save(
            Product(
                id = "prod-many",
                name = "Item",
                basePrice = 100.0,
                country = "Sweden",
                discounts = discounts
            )
        )
        
        val products = service.getProductsByCountry("Sweden")
        
        assertEquals(1, products.size)
        assertEquals(10, products[0].discounts.size)
        // Expected: 100 * (0.99^10) * 1.25 = 113.05
        assertEquals(113.05, products[0].finalPrice, 0.01,
            "Should handle many small discounts correctly")
    }
}
