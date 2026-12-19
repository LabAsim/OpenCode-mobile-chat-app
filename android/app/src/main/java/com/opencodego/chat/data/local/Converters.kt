package com.opencodego.chat.data.local

import androidx.room.TypeConverter
import com.opencodego.chat.data.model.AppJson
import com.opencodego.chat.data.model.Attachment
import kotlinx.serialization.encodeToString

class Converters {
    @TypeConverter
    fun attachmentsToJson(value: List<Attachment>): String = AppJson.encodeToString(value)

    @TypeConverter
    fun jsonToAttachments(value: String): List<Attachment> =
        runCatching { AppJson.decodeFromString<List<Attachment>>(value) }.getOrDefault(emptyList())
}
