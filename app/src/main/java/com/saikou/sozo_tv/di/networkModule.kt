package com.saikou.sozo_tv.di

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.saikou.sozo_tv.BuildConfig
import com.saikou.sozo_tv.data.local.pref.DeviceSessionStore
import com.saikou.sozo_tv.data.local.pref.ActiveProfileStore
import com.saikou.sozo_tv.data.extensions.ExtGroup
import com.saikou.sozo_tv.data.extensions.ExtensionEngine
import com.saikou.sozo_tv.data.remote.anilist.AnilistGraphQlClient
import com.saikou.sozo_tv.data.remote.anilist.AnilistLinkClient
import com.saikou.sozo_tv.data.remote.mal.MalApiClient
import com.saikou.sozo_tv.data.remote.mal.MalLinkClient
import com.saikou.sozo_tv.data.repository.HistoryEpisodes
import com.saikou.sozo_tv.data.repository.MalLinkStore
import com.saikou.sozo_tv.data.repository.MalRepository
import com.saikou.sozo_tv.data.repository.MalTracker
import com.saikou.sozo_tv.data.remote.device.DeviceAuthClient
import com.saikou.sozo_tv.data.remote.device.DeviceTokenAuthenticator
import okhttp3.Authenticator
import com.saikou.sozo_tv.data.remote.subtitles.SubtitleSearchClient
import com.saikou.sozo_tv.data.remote.subtitles.SubtitleTranslationClient
import com.saikou.sozo_tv.data.remote.version.AppVersionClient
import com.saikou.sozo_tv.data.remote.history.WatchHistorySyncClient
import com.saikou.sozo_tv.data.remote.lists.UserListsClient
import com.saikou.sozo_tv.data.repository.AnilistLinkStore
import com.saikou.sozo_tv.data.repository.AnilistRepository
import com.saikou.sozo_tv.data.repository.AnilistSourceRegistry
import com.saikou.sozo_tv.data.repository.AnilistTracker
import com.saikou.sozo_tv.data.repository.DeviceAuthRepository
import com.saikou.sozo_tv.data.remote.remote.RemoteControlClient
import com.saikou.sozo_tv.data.repository.RemoteControlManager
import com.saikou.sozo_tv.data.repository.OldBookmarks
import com.saikou.sozo_tv.data.repository.UserListsRepository
import com.saikou.sozo_tv.data.repository.WatchHistorySyncRepository
import com.saikou.sozo_tv.data.remote.profiles.ProfilesClient
import com.saikou.sozo_tv.data.repository.HouseholdProfileRepository
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.dsl.module
import java.util.concurrent.TimeUnit

val NetworkModule = module {

    // Aniyomi/CloudStream extension engine — the app's content backend.
    single { ExtensionEngine.shared }

    single<Gson> { GsonBuilder().create() }
    single { ActiveProfileStore(androidContext(), get()) }

    // Device sign-in. Deliberately on its OWN client — see createAuthOkHttpClient().
    single { DeviceSessionStore(androidContext()) }
    // The refresher is resolved lazily inside the lambda on purpose: DeviceAuthRepository
    // needs DeviceAuthClient, which needs this very client. Resolving at call time instead
    // of at construction breaks that cycle.
    single(named("authOkHttp")) {
        createAuthOkHttpClient(
            authenticator = DeviceTokenAuthenticator(
                apiHost = BuildConfig.SOZO_API_BASE_URL.toHttpUrlOrNull()?.host,
            ) {
                get<DeviceAuthRepository>().refreshNow()
            },
        )
    }
    // Account APIs see the household member selected on this TV. Device-auth
    // endpoints intentionally keep using authOkHttp without this header.
    single(named("profileOkHttp")) {
        createAuthOkHttpClient(
            authenticator = DeviceTokenAuthenticator(
                apiHost = BuildConfig.SOZO_API_BASE_URL.toHttpUrlOrNull()?.host,
            ) { get<DeviceAuthRepository>().refreshNow() },
            profileIdProvider = { get<ActiveProfileStore>().profileId() },
        )
    }
    // Third-party APIs that carry their own tokens (AniList, MyAnimeList). Same platform TLS as
    // the auth client, but no Sozo authenticator: their 401s are not ours to answer.
    single(named("trackerOkHttp")) { createAuthOkHttpClient() }
    single {
        DeviceAuthClient(
            okHttpClient = get(named("authOkHttp")),
            gson = get(),
            baseUrl = BuildConfig.SOZO_API_BASE_URL,
        )
    }
    single { DeviceAuthRepository(client = get(), store = get()) }
    single {
        ProfilesClient(
            client = get(named("profileOkHttp")),
            gson = get(),
            baseUrl = BuildConfig.SOZO_API_BASE_URL,
            tokenProvider = { get<DeviceAuthRepository>().accessToken() },
        )
    }
    single {
        HouseholdProfileRepository(
            context = androidContext(), client = get(), activeStore = get(), gson = get(), databases = get(),
        )
    }

    // My List and the title statuses. Shares the auth client (platform TLS, no body
    // logging) because it sends a bearer token; the token is read per-request through
    // DeviceAuthRepository so refreshes are picked up mid-session.
    single {
        UserListsClient(
            okHttpClient = get(named("profileOkHttp")),
            gson = get(),
            baseUrl = BuildConfig.SOZO_API_BASE_URL,
            tokenProvider = { get<DeviceAuthRepository>().accessToken() },
        )
    }
    single { OldBookmarks(databases = get()) }
    single {
        UserListsRepository(
            context = androidContext(),
            client = get(),
            profileStore = get(),
            account = { get<DeviceAuthRepository>().session.value?.userId },
            bookmarks = { namespace -> get<OldBookmarks>().load(namespace).portable },
        )
    }

    // The phone's remote. Same auth client and per-request token as the other
    // authenticated APIs, so a mid-session refresh is picked up on reconnect.
    single {
        RemoteControlClient(
            okHttpClient = get(named("profileOkHttp")),
            gson = get(),
            baseUrl = BuildConfig.SOZO_API_BASE_URL,
            tokenProvider = { get<DeviceAuthRepository>().accessToken() },
        )
    }
    single { RemoteControlManager(client = get(), store = get()) }

    single {
        WatchHistorySyncClient(
            okHttpClient = get(named("profileOkHttp")),
            gson = get(),
            baseUrl = BuildConfig.SOZO_API_BASE_URL,
            tokenProvider = { get<DeviceAuthRepository>().accessToken() },
        )
    }
    single {
        WatchHistorySyncRepository(
            context = androidContext(),
            client = get(),
            local = get(),
            profileStore = get(),
            serverSources = {
                runCatching { get<ExtensionEngine>().providers(ExtGroup.SERVER) }.getOrNull()?.ifEmpty { null }
            },
        )
    }
    single {
        HistoryEpisodes(
            local = get(),
            profile = get<ActiveProfileStore>()::namespace,
            load = get<ExtensionEngine>()::load,
        )
    }

    single {
        AnilistLinkClient(
            okHttpClient = get(named("profileOkHttp")),
            gson = get(),
            baseUrl = BuildConfig.SOZO_API_BASE_URL,
            tokenProvider = { get<DeviceAuthRepository>().accessToken() },
        )
    }
    single { AnilistGraphQlClient(okHttpClient = get(named("trackerOkHttp"))) }
    single { AnilistLinkStore(context = androidContext()) }
    single { AnilistSourceRegistry(context = androidContext()) }
    single { AnilistRepository(linkClient = get(), api = get(), links = get()) }
    single { AnilistTracker(repository = get(), links = get()) }

    // MyAnimeList. No connect flow here: the link is made on the phone and this
    // device inherits it from the account, exactly as AniList does.
    //
    // MalTracker holds the AniList side as a MATCHER — AniList search and media
    // reads need no token, and AniList publishes the MAL id for the same entry,
    // so a title matched once serves both trackers instead of being matched
    // twice, which is also matched wrong twice.
    single {
        MalLinkClient(
            okHttpClient = get(named("profileOkHttp")),
            gson = get(),
            baseUrl = BuildConfig.SOZO_API_BASE_URL,
            tokenProvider = { get<DeviceAuthRepository>().accessToken() },
        )
    }
    single { MalApiClient(okHttpClient = get(named("trackerOkHttp"))) }
    single { MalLinkStore(context = androidContext()) }
    single { MalRepository(linkClient = get(), api = get(), links = get()) }
    single {
        MalTracker(
            repository = get(),
            links = get(),
            anilistLinks = get(),
            anilistTracker = get(),
            anilistApi = get(),
        )
    }

    single {
        AppVersionClient(
            okHttpClient = get(named("authOkHttp")),
            gson = get(),
            baseUrl = BuildConfig.SOZO_API_BASE_URL,
        )
    }

    single {
        SubtitleSearchClient(
            okHttpClient = get(named("authOkHttp")),
            gson = get(),
            baseUrl = BuildConfig.SOZO_API_BASE_URL,
        )
    }
    single {
        SubtitleTranslationClient(
            okHttpClient = get(named("profileOkHttp")),
            gson = get(),
            baseUrl = BuildConfig.SOZO_API_BASE_URL,
            tokenProvider = { get<DeviceAuthRepository>().accessToken() },
        )
    }

}

/**
 * Auth transport. Platform TLS on purpose: no trust manager override, no hostname verifier
 * override, and no body logging — /auth/device/token returns the access AND refresh tokens in
 * its body, so this must never share the app's trust-all, log-everything content client.
 *
 * Read timeout sits above the server's own 15s request timeout so a 504 arrives as a real
 * response (retryable) rather than as a client-side abort.
 */
fun createAuthOkHttpClient(
    authenticator: Authenticator? = null,
    profileIdProvider: (() -> String?)? = null,
): OkHttpClient {
    val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC
        else HttpLoggingInterceptor.Level.NONE
    }

    return OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .addInterceptor(loggingInterceptor)
        .apply {
            if (profileIdProvider != null) addInterceptor(
                com.saikou.sozo_tv.data.remote.profiles.ProfileHeaderInterceptor(profileIdProvider)
            )
        }
        .retryOnConnectionFailure(true)
        .apply { if (authenticator != null) authenticator(authenticator) }
        .build()
}
