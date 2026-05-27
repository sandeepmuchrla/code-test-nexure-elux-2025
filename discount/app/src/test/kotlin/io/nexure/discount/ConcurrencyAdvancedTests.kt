package io.nexure.discount

import com.mongodb.kotlin.client.coroutine.MongoClient
import io.nexure.discount.model.Discount
import io.nexure.discount.model.Product
import io.nexure.discount.repository.ProductRepository
import io.nexure.discount.service.ProductService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
 * Advanced concurrency and race condition tests
 */
class ConcurrencyAdvancedTests {
    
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
    fun `should handle concurrent reads while applying discounts`() = runBlocking {
        repository.save(
            Product(
                id = "prod-read-write",
                name = "Item",
                basePrice = 100.0,
                country = "Sweden",
                discounts = emptyList()
            )
        )
        
        val writeJobs = List(10) { index ->
            async(Dispatchers.IO) {
                service.applyDiscount("prod-read-write", Discount("WRITE_$index", 1.0))
            }
        }
        
        val readJobs = List(20) {
            async(Dispatchers.IO) {
                service.getProductsByCountry("Sweden")
            }
        }
        
        val writeResults = writeJobs.awaitAll()
        val readResults = readJobs.awaitAll()
        
        writeResults.forEach { assertNotNull(it) }
        readResults.forEach { 
            assertEquals(1, it.size)
            assertEquals("prod-read-write", it[0].id)
        }
        
        val finalProduct = repository.findById("prod-read-write")
        assertNotNull(finalProduct)
        assertEquals(10, finalProduct.discounts.size, "Should have all 10 discounts")
    }
    
    @Test
    fun `should handle concurrent discount applications to multiple products`() = runBlocking {
        val productIds = (1..5).map { "prod-$it" }
        
        productIds.forEach { id ->
            repository.save(
                Product(
                    id = id,
                    name = "Item $id",
                    basePrice = 100.0,
                    country = "Germany",
                    discounts = emptyList()
                )
            )
        }
        
        val jobs = productIds.flatMap { productId ->
            (1..5).map { discountIndex ->
                async(Dispatchers.IO) {
                    service.applyDiscount(productId, Discount("DISCOUNT_$discountIndex", 5.0))
                }
            }
        }
        
        val results = jobs.awaitAll()
        
        assertEquals(25, results.size)
        results.forEach { assertNotNull(it) }
        
        productIds.forEach { productId ->
            val product = repository.findById(productId)
            assertNotNull(product)
            assertEquals(5, product.discounts.size, "Each product should have 5 discounts")
        }
    }
    
    @Test
    fun `should handle rapid sequential discount applications`() = runBlocking {
        repository.save(
            Product(
                id = "prod-rapid",
                name = "Item",
                basePrice = 100.0,
                country = "France",
                discounts = emptyList()
            )
        )
        
        repeat(50) { index ->
            val result = service.applyDiscount("prod-rapid", Discount("RAPID_$index", 0.5))
            assertNotNull(result)
        }
        
        val finalProduct = repository.findById("prod-rapid")
        assertNotNull(finalProduct)
        assertEquals(50, finalProduct.discounts.size)
        
        val discountIds = finalProduct.discounts.map { it.discountId }.toSet()
        assertEquals(50, discountIds.size, "All discounts should be unique")
    }
    
    @Test
    fun `should handle concurrent idempotent discount applications`() = runBlocking {
        repository.save(
            Product(
                id = "prod-idempotent",
                name = "Item",
                basePrice = 100.0,
                country = "Sweden",
                discounts = emptyList()
            )
        )
        
        val sameDiscount = Discount("SAME", 10.0)
        
        val jobs = List(100) {
            async(Dispatchers.IO) {
                service.applyDiscount("prod-idempotent", sameDiscount)
            }
        }
        
        val results = jobs.awaitAll()
        
        results.forEach { assertNotNull(it) }
        
        val finalProduct = repository.findById("prod-idempotent")
        assertNotNull(finalProduct)
        assertEquals(1, finalProduct.discounts.size, 
            "Should only have one discount despite 100 concurrent applications")
        assertEquals("SAME", finalProduct.discounts[0].discountId)
    }
    
    @Test
    fun `should handle mixed concurrent operations on same product`() = runBlocking {
        repository.save(
            Product(
                id = "prod-mixed",
                name = "Item",
                basePrice = 100.0,
                country = "Germany",
                discounts = emptyList()
            )
        )
        
        val uniqueDiscounts = List(20) { index ->
            async(Dispatchers.IO) {
                service.applyDiscount("prod-mixed", Discount("UNIQUE_$index", 2.0))
            }
        }
        
        val duplicateDiscounts = List(30) {
            async(Dispatchers.IO) {
                service.applyDiscount("prod-mixed", Discount("DUPLICATE", 5.0))
            }
        }
        
        val reads = List(50) {
            async(Dispatchers.IO) {
                repository.findById("prod-mixed")
            }
        }
        
        val uniqueResults = uniqueDiscounts.awaitAll()
        val duplicateResults = duplicateDiscounts.awaitAll()
        val readResults = reads.awaitAll()
        
        uniqueResults.forEach { assertNotNull(it) }
        duplicateResults.forEach { assertNotNull(it) }
        readResults.forEach { assertNotNull(it) }
        
        val finalProduct = repository.findById("prod-mixed")
        assertNotNull(finalProduct)
        assertEquals(21, finalProduct.discounts.size, 
            "Should have 20 unique + 1 duplicate discount")
        
        val discountIds = finalProduct.discounts.map { it.discountId }.toSet()
        assertTrue(discountIds.contains("DUPLICATE"))
        (0 until 20).forEach { index ->
            assertTrue(discountIds.contains("UNIQUE_$index"))
        }
    }
    
    @Test
    fun `should handle concurrent operations on non-existent products`() = runBlocking {
        val jobs = List(50) { index ->
            async(Dispatchers.IO) {
                service.applyDiscount("non-existent-$index", Discount("TEST", 10.0))
            }
        }
        
        val results = jobs.awaitAll()
        
        results.forEach { result ->
            assertEquals(null, result, "Should return null for non-existent products")
        }
    }
    
    @Test
    fun `should maintain data consistency under heavy concurrent load`() = runBlocking {
        val productCount = 10
        val discountsPerProduct = 10
        val concurrentOperations = 5
        
        (1..productCount).forEach { id ->
            repository.save(
                Product(
                    id = "load-$id",
                    name = "Item $id",
                    basePrice = 100.0,
                    country = "Sweden",
                    discounts = emptyList()
                )
            )
        }
        
        val jobs = (1..productCount).flatMap { productId ->
            (1..discountsPerProduct).flatMap { discountId ->
                (1..concurrentOperations).map {
                    async(Dispatchers.IO) {
                        service.applyDiscount(
                            "load-$productId",
                            Discount("D${productId}_$discountId", 1.0)
                        )
                    }
                }
            }
        }
        
        val results = jobs.awaitAll()
        results.forEach { assertNotNull(it) }
        
        (1..productCount).forEach { productId ->
            val product = repository.findById("load-$productId")
            assertNotNull(product)
            assertEquals(discountsPerProduct, product.discounts.size,
                "Product load-$productId should have exactly $discountsPerProduct discounts")
            
            val discountIds = product.discounts.map { it.discountId }.toSet()
            assertEquals(discountsPerProduct, discountIds.size,
                "All discounts should be unique for product load-$productId")
        }
    }
}
