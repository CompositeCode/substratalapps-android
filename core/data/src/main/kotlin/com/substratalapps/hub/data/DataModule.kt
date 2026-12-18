package com.substratalapps.hub.data

import com.substratalapps.hub.network.ApiClientFactory
import com.substratalapps.hub.network.ApiConfig
import com.substratalapps.hub.network.ApiEvents
import com.substratalapps.hub.network.ApiVersionMonitor
import com.substratalapps.hub.network.SessionTokenProvider
import com.substratalapps.hub.network.SubstratalApi
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

/** The API client used only for token refresh (see ApiClientFactory.authOkHttp). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AuthApi

/** Wires the API client. The app module provides [ApiConfig] from its BuildConfig. */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides @Singleton
    fun versionMonitor(config: ApiConfig) = ApiVersionMonitor(config.apiVersion)

    @Provides @Singleton
    fun apiEvents() = ApiEvents()

    @Provides @Singleton
    fun okHttp(config: ApiConfig, tokens: SessionTokenProvider, monitor: ApiVersionMonitor, events: ApiEvents): OkHttpClient =
        ApiClientFactory.okHttp(config, tokens, monitor, events)

    /** Lives as long as the app, for work that outlasts any screen (capabilities refresh on 403). */
    @Provides @Singleton @ApplicationScope
    fun applicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides @Singleton
    fun api(config: ApiConfig, client: OkHttpClient): SubstratalApi = ApiClientFactory.api(config, client)

    @Provides @Singleton @AuthApi
    fun authApi(config: ApiConfig, monitor: ApiVersionMonitor): SubstratalApi =
        ApiClientFactory.api(config, ApiClientFactory.authOkHttp(config, monitor))
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SessionModule {
    @Binds
    abstract fun tokenProvider(impl: SessionRepository): SessionTokenProvider

    @Binds
    abstract fun sessionStore(impl: SecureTokenStore): SessionStore
}
