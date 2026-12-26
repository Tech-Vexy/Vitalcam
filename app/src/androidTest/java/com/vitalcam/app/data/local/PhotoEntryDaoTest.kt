package com.vitalcam.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoEntryDaoTest {
    private lateinit var database: VitalCamDatabase
    private val dao: PhotoEntryDao
        get() = database.photoEntryDao()

    @Before
    fun createDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, VitalCamDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun emptyHistoryEmitsNoEntries() = runBlocking {
        assertTrue(dao.observeAll().first().isEmpty())
    }

    @Test
    fun entriesPersistTheirPhotoVitalsAndNewestFirstOrder() = runBlocking {
        dao.insert(
            PhotoEntryEntity(
                photoUri = "content://photos/older",
                pulseRateBpm = 70.0,
                breathingRateBpm = 13.0,
                capturedAtMillis = 1_000L,
            ),
        )
        dao.insert(
            PhotoEntryEntity(
                photoUri = "content://photos/newer",
                pulseRateBpm = 82.0,
                breathingRateBpm = 16.0,
                capturedAtMillis = 2_000L,
            ),
        )

        val entries = dao.observeAll().first()

        assertEquals(listOf(2_000L, 1_000L), entries.map { it.capturedAtMillis })
        assertEquals("content://photos/newer", entries.first().photoUri)
        assertEquals(82.0, entries.first().pulseRateBpm!!, 0.0)
        assertEquals(16.0, entries.first().breathingRateBpm!!, 0.0)
    }

    @Test
    fun entriesCanPersistWithoutVitals() = runBlocking {
        val entryId = dao.insert(
            PhotoEntryEntity(
                photoUri = "content://photos/no-vitals",
                pulseRateBpm = null,
                breathingRateBpm = null,
                capturedAtMillis = 4_000L,
            ),
        )

        val entry = dao.observeById(entryId).first()

        assertNull(entry?.pulseRateBpm)
        assertNull(entry?.breathingRateBpm)
        assertNull(entry?.facialExpression)
        assertNull(entry?.facialExpressionConfidence)
    }

    @Test
    fun entriesPersistFacialExpressionAndConfidence() = runBlocking {
        val entryId = dao.insert(
            PhotoEntryEntity(
                photoUri = "content://photos/expression",
                pulseRateBpm = 74.0,
                breathingRateBpm = 15.0,
                capturedAtMillis = 5_000L,
                facialExpression = "Happy",
                facialExpressionConfidence = 91.5f,
            ),
        )

        val entry = dao.observeById(entryId).first()

        assertEquals("Happy", entry?.facialExpression)
        assertEquals(91.5f, entry?.facialExpressionConfidence!!, 0.0f)
    }

    @Test
    fun deletingAnEntryRemovesItFromHistory() = runBlocking {
        val entryId = dao.insert(
            PhotoEntryEntity(
                photoUri = "content://photos/delete-me",
                pulseRateBpm = 76.0,
                breathingRateBpm = 15.0,
                capturedAtMillis = 3_000L,
            ),
        )

        dao.deleteById(entryId)

        assertTrue(dao.observeAll().first().isEmpty())
    }
}