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
import kotlin.test.assertTrue

/**
 * Data validation and boundary tests
 */
class DataValidationTests {
    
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
    fun `should handle product with negative base price`() = runBlocking {
        repository.save(
            Product(
                id = "negative-price",
                name = "Item",
                basePrice = -100.0,
                country = "Sweden",
                discounts = emptyList()
            )
        )
        
        val products = service.getProductsByCountry("Sweden")
        
        assertEquals(1, products.size)
        // Expected: -100 * 1.25 = -125.0
        assertEquals(-125.0, products[0].finalPrice, 0.01,
            "Should handle negative prices (though not recommended)")
    }
    
    @Test
    fun `should handle product with zero base price`() = runBlocking {
        repository.save(
            Product(
                id = "zero-price",
                name = "Free Item",
                basePrice = 0.0,
                country = "Germany",
                discounts = emptyList()
            )
        )
        
        val products = service.getProductsByCountry("Germany")
        
        assertEquals(1, products.size)
        assertEquals(0.0, products[0].finalPrice, 0.01)
    }
    
    @Test
    fun `should handle product with empty name`() = runBlocking {
        repository.save(
            Product(
                id = "empty-name",
                name = "",
                basePrice = 100.0,
                country = "France",
                discounts = emptyList()
            )
        )
        
        val products = service.getProductsByCountry("France")
        
        assertEquals(1, products.size)
        assertEquals("", products[0].name)
        assertEquals(120.0, products[0].finalPrice, 0.01)
    }
    
    @Test
    fun `should handle product with very long name`() = runBlocking {
        val longName = "A".repeat(1000)
        
        repository.save(
            Product(
                id = "long-name",
                name = longName,
                basePrice = 100.0,
                country = "Sweden",
                discounts = emptyList()
            )
        )
        
        val products = service.getProductsByCountry("Sweden")
        
        assertEquals(1, products.size)
        assertEquals(longName, products[0].name)
    }
    
    @Test
    fun `should handle product with special characters in name`() = runBlocking {
        val specialNames = listOf(
            "Product™",
            "Item® with symbols",
            "Test & Co.",
            "Price: $99.99",
            "Emoji 🎉 Product"
        )
        
        specialNames.forEachIndexed { index, name ->
            repository.save(
                Product(
                    id = "special-$index",
                    name = name,
                    basePrice = 100.0,
                    country = "Germany",
                    discounts = emptyList()
                )
            )
        }
        
        val products = service.getProductsByCountry("Germany")
        
        assertEquals(specialNames.size, products.size)
        products.forEach { product ->
            assertTrue(specialNames.contains(product.name))
        }
    }
    
    @Test
    fun `should handle discount with empty ID`() = runBlocking {
        repository.save(
            Product(
                id = "empty-discount-id",
                name = "Item",
                basePrice = 100.0,
                country = "Sweden",
                discounts = emptyList()
            )
        )
        
        val result = service.applyDiscount("empty-discount-id", Discount("", 10.0))
        
        assertNotNull(result)
        assertEquals(1, result.discounts.size)
        assertEquals("", result.discounts[0].discountId)
    }
    
    @Test
    fun `should handle discount with very long ID`() = runBlocking {
        val longId = "DISCOUNT_" + "A".repeat(500)
        
        repository.save(
            Product(
                id = "long-discount-id",
                name = "Item",
                basePrice = 100.0,
                country = "France",
                discounts = emptyList()
            )
        )
        
        val result = service.applyDiscount("long-discount-id", Discount(longId, 10.0))
        
        assertNotNull(result)
        assertEquals(1, result.discounts.size)
        assertEquals(longId, result.discounts[0].discountId)
    }
    
    @Test
    fun `should handle discount with special characters in ID`() = runBlocking {
        repository.save(
            Product(
                id = "special-discount",
                name = "Item",
                basePrice = 100.0,
                country = "Germany",
                discounts = emptyList()
            )
        )
        
        val specialIds = listOf(
            "DISCOUNT-2024",
            "DISCOUNT_SPECIAL",
            "DISCOUNT.PROMO",
            "DISCOUNT@EMAIL",
            "DISCOUNT#HASH"
        )
        
        specialIds.forEach { discountId ->
            val result = service.applyDiscount("special-discount", Discount(discountId, 5.0))
            assertNotNull(result)
        }
        
        val finalProduct = repository.findById("special-discount")
        assertNotNull(finalProduct)
        assertEquals(specialIds.size, finalProduct.discounts.size)
    }
    
    @Test
    fun `should handle product with very long ID`() = runBlocking {
        val longId = "PRODUCT_" + "A".repeat(500)
        
        repository.save(
            Product(
                id = longId,
                name = "Item",
                basePrice = 100.0,
                country = "Sweden",
                discounts = emptyList()
            )
        )
        
        val result = service.applyDiscount(longId, Discount("TEST", 10.0))
        
        assertNotNull(result)
        assertEquals(longId, result.id)
    }
    
    @Test
    fun `should handle fractional discount percentages`() = runBlocking {
        repository.save(
            Product(
                id = "fractional",
                name = "Item",
                basePrice = 100.0,
                country = "Sweden",
                discounts = emptyList()
            )
        )
        
        val result = service.applyDiscount("fractional", Discount("FRAC", 12.5))
        
        assertNotNull(result)
        // Expected: 100 * (1 - 0.125) * 1.25 = 109.375
        assertEquals(109.375, result.finalPrice, 0.001)
    }
    
    @Test
    fun `should handle very precise discount percentages`() = runBlocking {
        repository.save(
            Product(
                id = "precise",
                name = "Item",
                basePrice = 100.0,
                country = "Germany",
                discounts = emptyList()
            )
        )
        
        val result = service.applyDiscount("precise", Discount("PRECISE", 12.345678))
        
        assertNotNull(result)
        // Expected: 100 * (1 - 0.12345678) * 1.19 = 104.31
        assertEquals(104.31, result.finalPrice, 0.01)
    }
    
    @Test
    fun `should handle updating existing product`() = runBlocking {
        val product = Product(
            id = "update-test",
            name = "Original",
            basePrice = 100.0,
            country = "Sweden",
            discounts = emptyList()
        )
        
        repository.save(product)
        
        val updated = product.copy(
            name = "Updated",
            basePrice = 200.0
        )
        
        repository.save(updated)
        
        val retrieved = repository.findById("update-test")
        assertNotNull(retrieved)
        assertEquals("Updated", retrieved.name)
        assertEquals(200.0, retrieved.basePrice)
    }
    
    @Test
    fun `should handle product with whitespace in fields`() = runBlocking {
        repository.save(
            Product(
                id = " whitespace-id ",
                name = " Product Name ",
                basePrice = 100.0,
                country = " Sweden ",
                discounts = emptyList()
            )
        )
        
        val result = repository.findById(" whitespace-id ")
        assertNotNull(result)
        assertEquals(" Product Name ", result.name)
        assertEquals(" Sweden ", result.country)
    }
    
    @Test
    fun `should handle multiple products with same name but different IDs`() = runBlocking {
        (1..5).forEach { index ->
            repository.save(
                Product(
                    id = "prod-$index",
                    name = "Same Name",
                    basePrice = 100.0 * index,
                    country = "France",
                    discounts = emptyList()
                )
            )
        }
        
        val products = service.getProductsByCountry("France")
        
        assertEquals(5, products.size)
        products.forEach { product ->
            assertEquals("Same Name", product.name)
        }
        
        val uniqueIds = products.map { it.id }.toSet()
        assertEquals(5, uniqueIds.size)
    }
}
