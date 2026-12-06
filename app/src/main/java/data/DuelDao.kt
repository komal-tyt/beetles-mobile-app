package data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DuelDao {
    @Insert
    suspend fun insert(record: DuelRecord)

    @Query("SELECT * FROM duels ORDER BY date DESC")
    fun getAllDuels(): Flow<List<DuelRecord>>

    @Query("DELETE FROM duels")
    suspend fun deleteAll()
}