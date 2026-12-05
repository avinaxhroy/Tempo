package me.avinas.tempo.di

import com.squareup.moshi.Moshi
import me.avinas.tempo.data.remote.lastfm.LastFmApi
import me.avinas.tempo.data.remote.lastfm.LastFmSingleOrListAdapterFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import me.avinas.tempo.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

/**
 * Provides Last.fm API client for track and artist tags/genres fallback.
 */
@Module
@InstallIn(SingletonComponent::class)
object LastFmModule {

    @Provides
    @Singleton
    @Named("lastfm")
    fun provideLastFmOkHttpClient(): OkHttpClient {
        val redactedLogger =
            HttpLoggingInterceptor.Logger { message ->
                val sanitized = message.replace(Regex("api_key=[^&\\s]+"), "api_key=REDACTED")
                HttpLoggingInterceptor.Logger.DEFAULT.log(sanitized)
            }
        val logging =
            HttpLoggingInterceptor(redactedLogger).apply {
                level =
                    if (BuildConfig.DEBUG) {
                        HttpLoggingInterceptor.Level.BASIC
                    } else {
                        HttpLoggingInterceptor.Level.NONE
                    }
            }

        // Retries and rate-limit backoff are handled in coroutine code inside LastFmImportService
        // so cancellation is immediate and retries are never multiplied across layers.
        return OkHttpClient.Builder()
            .addInterceptor(logging)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Retrofit client for Last.fm API.
     */
    @Provides
    @Singleton
    @Named("lastfm")
    fun provideLastFmRetrofit(
        @Named("lastfm") okHttpClient: OkHttpClient,
        moshi: Moshi
    ): Retrofit {
        val lastFmMoshi =
            moshi
                .newBuilder()
                .add(LastFmSingleOrListAdapterFactory())
                .build()
        return Retrofit.Builder()
            .baseUrl(LastFmApi.BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(lastFmMoshi))
            .build()
    }

    /**
     * Last.fm API interface.
     */
    @Provides
    @Singleton
    fun provideLastFmApi(
        @Named("lastfm") retrofit: Retrofit
    ): LastFmApi {
        return retrofit.create(LastFmApi::class.java)
    }
}
