package me.avinas.tempo.data.remote.listenbrainz

import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * ListenBrainz HTTP API v1.
 *
 * Docs: https://listenbrainz.readthedocs.io/en/latest/users/api/
 */
interface ListenBrainzApi {
    companion object {
        const val BASE_URL = "https://api.listenbrainz.org/"
        const val MAX_ITEMS_PER_GET = 1000
    }

    @GET("1/validate-token")
    suspend fun validateToken(
        @Header("Authorization") authHeader: String,
    ): Response<ListenBrainzValidateTokenResponse>

    @GET("1/user/{user_name}/listen-count")
    suspend fun getListenCount(
        @Path("user_name") username: String,
        @Header("Authorization") authHeader: String? = null,
    ): Response<ListenBrainzListenCountResponse>

    @GET("1/user/{user_name}/listens")
    suspend fun getUserListens(
        @Path("user_name") username: String,
        @Query("count") count: Int = MAX_ITEMS_PER_GET,
        @Query("max_ts") maxTs: Long? = null,
        @Query("min_ts") minTs: Long? = null,
        @Header("Authorization") authHeader: String? = null,
    ): Response<ListenBrainzListensResponse>

    @GET("1/stats/user/{user_name}/recordings")
    suspend fun getUserTopRecordings(
        @Path("user_name") username: String,
        @Query("range") range: String = "all_time",
        @Query("count") count: Int = 100,
        @Query("offset") offset: Int = 0,
        @Header("Authorization") authHeader: String? = null,
    ): Response<ListenBrainzTopRecordingsResponse>

    @GET("1/feedback/user/{user_name}/get-feedback")
    suspend fun getUserFeedback(
        @Path("user_name") username: String,
        @Query("score") score: Int = 1,
        @Query("count") count: Int = 100,
        @Query("offset") offset: Int = 0,
        @Query("metadata") metadata: Boolean = true,
        @Header("Authorization") authHeader: String? = null,
    ): Response<ListenBrainzFeedbackResponse>
}
