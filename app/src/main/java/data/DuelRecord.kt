package data


import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "duels")
data class DuelRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val roomId: String,
    val hostName: String,
    val guestName: String,
    val hostScore: Int,
    val guestScore: Int,
    val winner: String,
    val date: Long = System.currentTimeMillis()
)