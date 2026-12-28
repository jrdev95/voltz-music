package player.core.data

import android.content.Context
import androidx.room.Room

fun createPlayerDatabase(context: Context): PlayerDatabase =
    Room.databaseBuilder<PlayerDatabase>(context.applicationContext, "player.db").open()
