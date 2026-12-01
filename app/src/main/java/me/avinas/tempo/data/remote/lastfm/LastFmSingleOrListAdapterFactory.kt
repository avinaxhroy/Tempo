package me.avinas.tempo.data.remote.lastfm

import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.lang.reflect.Type

/**
 * Moshi adapter factory that normalizes Last.fm's XML-to-JSON list quirk.
 *
 * Last.fm's API frequently serializes a 1-element list (e.g. `recenttracks.track`,
 * `toptracks.track`, `lovedtracks.track`, `toptags.tag`) as a single JSON object `{...}`
 * instead of a 1-element array `[{...}]`, or as an empty string `""` when empty.
 */
class LastFmSingleOrListAdapterFactory : JsonAdapter.Factory {
    override fun create(
        type: Type,
        annotations: Set<Annotation>,
        moshi: Moshi,
    ): JsonAdapter<*>? {
        if (annotations.isNotEmpty()) return null
        val rawType = Types.getRawType(type)
        if (rawType != List::class.java) return null

        val elementType = Types.collectionElementType(type, Collection::class.java)
        val elementAdapter: JsonAdapter<Any> = moshi.adapter(elementType)

        return object : JsonAdapter<List<Any?>>() {
            override fun fromJson(reader: JsonReader): List<Any?>? =
                when (reader.peek()) {
                    JsonReader.Token.NULL -> {
                        reader.nextNull<Unit>()
                        null
                    }

                    JsonReader.Token.BEGIN_ARRAY -> {
                        val list = ArrayList<Any?>()
                        reader.beginArray()
                        while (reader.hasNext()) {
                            list.add(elementAdapter.fromJson(reader))
                        }
                        reader.endArray()
                        list
                    }

                    JsonReader.Token.BEGIN_OBJECT -> {
                        val single = elementAdapter.fromJson(reader)
                        if (single != null) listOf(single) else emptyList()
                    }

                    JsonReader.Token.STRING -> {
                        // Last.fm emits "" for empty containers in some endpoints
                        reader.nextString()
                        emptyList()
                    }

                    else -> {
                        reader.skipValue()
                        emptyList()
                    }
                }

            override fun toJson(
                writer: JsonWriter,
                value: List<Any?>?,
            ) {
                if (value == null) {
                    writer.nullValue()
                    return
                }
                writer.beginArray()
                for (item in value) {
                    elementAdapter.toJson(writer, item)
                }
                writer.endArray()
            }
        }
    }
}
