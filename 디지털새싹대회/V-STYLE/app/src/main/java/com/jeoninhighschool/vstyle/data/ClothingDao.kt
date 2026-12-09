package com.jeoninhighschool.vstyle.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ClothingDao {
    @Query("SELECT * FROM clothing_items ORDER BY createdAt DESC")
    fun getAllItems(): Flow<List<ClothingItem>>

    @Query("SELECT * FROM clothing_items ORDER BY createdAt DESC")
    suspend fun getAllItemsSnapshot(): List<ClothingItem>

    @Query("SELECT * FROM clothing_items WHERE id = :id")
    suspend fun getItemById(id: Long): ClothingItem?

    @Query("UPDATE clothing_items SET imagePath = :imagePath WHERE id = :id")
    suspend fun updateImagePath(id: Long, imagePath: String?)

    @Query("SELECT * FROM clothing_items WHERE category = :category ORDER BY createdAt DESC")
    fun getItemsByCategory(category: String): Flow<List<ClothingItem>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(item: ClothingItem): Long

    @Query("UPDATE clothing_items SET tags = :tags, embedding = :embedding WHERE id = :id")
    suspend fun updateTags(id: Long, tags: String, embedding: ByteArray?)

    @Query("UPDATE clothing_items SET label = :label, colorTag = :colorTag WHERE id = :id")
    suspend fun updateColor(id: Long, label: String, colorTag: String)

    @Query("UPDATE clothing_items SET label = :label, colorTag = :colorTag, tags = :tags WHERE id = :id")
    suspend fun updateDetails(id: Long, label: String, colorTag: String, tags: String)

    @Update
    suspend fun updateItem(item: ClothingItem)

    @Delete
    suspend fun deleteItem(item: ClothingItem)

    @Query("DELETE FROM clothing_items WHERE id = :id")
    suspend fun deleteItemById(id: Long)
}
