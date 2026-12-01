package me.avinas.tempo.di

import com.squareup.moshi.Moshi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import me.avinas.tempo.BuildConfig
import me.avinas.tempo.data.remote.listenbrainz.ListenBrainzApi
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

/**
 * Provides ListenBrainz API client.
 *
 * Intentionally omits the blocking Thread.sleep RetryInterceptor so rate limiting and retries
 * remain fully coroutine-cancellable inside [me.avinas.tempo.data.listenbrainz.ListenBrainzImportService].
 */
@Module
@InstallIn(SingletonComponent::class)
object ListenBrainzModule {
    @Provides
    @Singleton
    @Named("listenbrainz")
    fun provideListenBrainzOkHttpClient(): OkHttpClient {
        val headerInterceptor =
            Interceptor { chain ->
                val request =
                    chain
                        .request()
                        .newBuilder()
                        .header("User-Agent", BuildConfig.MUSICBRAINZ_USER_AGENT)
                        .header("Accept", "application/json")
                        .build()
                chain.proceed(request)
            }

        val logging =
            HttpLoggingInterceptor().apply {
                redactHeader("Authorization")
                level =
                    if (BuildConfig.DEBUG) {
                        HttpLoggingInterceptor.Level.BASIC
                    } else {
                        HttpLoggingInterceptor.Level.NONE
                    }
            }

        return OkHttpClient
            .Builder()
            .addInterceptor(headerInterceptor)
            .addInterceptor(logging)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    @Named("listenbrainz")
    fun provideListenBrainzRetrofit(
        @Named("listenbrainz") okHttpClient: OkHttpClient,
        moshi: Moshi,
    ): Retrofit =
        Retrofit
            .Builder()
            .baseUrl(ListenBrainzApi.BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()

    @Provides
    @Singleton
    fun provideListenBrainzApi(
        @Named("listenbrainz") retrofit: Retrofit,
    ): ListenBrainzApi = retrofit.create(ListenBrainzApi::class.java)
}
