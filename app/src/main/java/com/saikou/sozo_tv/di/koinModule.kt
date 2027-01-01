package com.saikou.sozo_tv.di

import android.content.Context
import com.google.firebase.database.FirebaseDatabase
import com.saikou.sozo_tv.data.repository.AnilistRepository
import com.saikou.sozo_tv.presentation.viewmodel.AnilistViewModel
import com.saikou.sozo_tv.data.local.database.ProfileDatabaseProvider
import com.saikou.sozo_tv.data.local.pref.ActiveProfileStore
import com.saikou.sozo_tv.data.local.pref.PreferenceManager
import com.saikou.sozo_tv.data.repository.CategoriesRepositoryImpl
import com.saikou.sozo_tv.data.repository.CharacterBookmarkRepositoryImpl
import com.saikou.sozo_tv.data.repository.DetailRepositoryImpl
import com.saikou.sozo_tv.data.repository.HomeRepositoryImpl
import com.saikou.sozo_tv.data.repository.ImdbHomeRepositoryImpl
import com.saikou.sozo_tv.data.repository.ProfileRepositoryImpl
import com.saikou.sozo_tv.data.repository.SearchRepositoryImpl
import com.saikou.sozo_tv.data.repository.SharedPrefsSettingsRepository
import com.saikou.sozo_tv.data.repository.TrailerRepository
import com.saikou.sozo_tv.data.repository.ViewAllRepositoryImpl
import com.saikou.sozo_tv.data.repository.WatchHistoryRepositoryImpl
import com.saikou.sozo_tv.domain.repository.CategoriesRepository
import com.saikou.sozo_tv.domain.repository.CharacterBookmarkRepository
import com.saikou.sozo_tv.domain.repository.DetailRepository
import com.saikou.sozo_tv.domain.repository.HomeRepository
import com.saikou.sozo_tv.domain.repository.ProfileRepository
import com.saikou.sozo_tv.domain.repository.SearchRepository
import com.saikou.sozo_tv.domain.repository.SettingsRepository
import com.saikou.sozo_tv.domain.repository.TMDBHomeRepository
import com.saikou.sozo_tv.domain.repository.ViewAllRepository
import com.saikou.sozo_tv.domain.repository.WatchHistoryRepository
import com.saikou.sozo_tv.presentation.viewmodel.BookmarkViewModel
import com.saikou.sozo_tv.presentation.viewmodel.CastDetailViewModel
import com.saikou.sozo_tv.presentation.viewmodel.CategoriesViewModel
import com.saikou.sozo_tv.presentation.viewmodel.DetailViewModel
import com.saikou.sozo_tv.presentation.viewmodel.DeviceLoginViewModel
import com.saikou.sozo_tv.presentation.viewmodel.EpisodeViewModel
import com.saikou.sozo_tv.presentation.viewmodel.HomeViewModel
import com.saikou.sozo_tv.presentation.viewmodel.LiveTvViewModel
import com.saikou.sozo_tv.presentation.viewmodel.NewsViewModel
import com.saikou.sozo_tv.presentation.viewmodel.PlayAnimeViewModel
import com.saikou.sozo_tv.presentation.viewmodel.SearchViewModel
import com.saikou.sozo_tv.presentation.viewmodel.SettingsViewModel
import com.saikou.sozo_tv.presentation.viewmodel.SplashViewModel
import com.saikou.sozo_tv.presentation.viewmodel.TvGardenViewModel
import com.saikou.sozo_tv.presentation.viewmodel.UpdateViewModel
import com.saikou.sozo_tv.domain.update.UpdateDownloads
import com.saikou.sozo_tv.presentation.viewmodel.ViewAllViewModel
import com.saikou.sozo_tv.presentation.viewmodel.WrongTitleViewModel
import com.saikou.sozo_tv.services.FirebaseService
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidApplication
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.dsl.module

val koinModule = module {
    single { ProfileDatabaseProvider(androidApplication(), get()) }
    factory { get<ProfileDatabaseProvider>().movieDao() }
    factory { get<ProfileDatabaseProvider>().channelDao() }
    factory { get<ProfileDatabaseProvider>().historyDao() }
    factory { get<ProfileDatabaseProvider>().characterDao() }
    single { PreferenceManager(profileStore = get<ActiveProfileStore>()) }
    single<HomeRepository> {
        HomeRepositoryImpl(engine = get())
    }
    single<ViewAllRepository> {
        ViewAllRepositoryImpl(engine = get())
    }
    single<SettingsRepository> {
        SharedPrefsSettingsRepository(get())
    }
    single<TMDBHomeRepository> {
        ImdbHomeRepositoryImpl(engine = get())
    }

    single<WatchHistoryRepository> {
        WatchHistoryRepositoryImpl(databases = get())
    }

    single<CharacterBookmarkRepository> {
        CharacterBookmarkRepositoryImpl(databases = get())
    }
    single<SearchRepository> {
        SearchRepositoryImpl(engine = get())
    }
    single<ProfileRepository> { ProfileRepositoryImpl(store = get()) }
    single<CategoriesRepository> {
        CategoriesRepositoryImpl(engine = get())
    }
    single<DetailRepository> {
        DetailRepositoryImpl(engine = get(), links = get(), sourceRegistry = get())
    }
    single { TrailerRepository() }
    viewModel { HomeViewModel(repo = get(), imdbRepo = get(), historyRepository = get()) }
    viewModel { TvGardenViewModel(get()) }
    viewModel { EpisodeViewModel(watchHistoryRepository = get()) }
    viewModel { WrongTitleViewModel() }
    viewModel {
        UpdateViewModel(UpdateDownloads(androidContext().getSharedPreferences("app_update", Context.MODE_PRIVATE)))
    }
    viewModel { AnilistViewModel(repository = get()) }
    viewModel { ViewAllViewModel(get()) }
    viewModel { SettingsViewModel(get(), profileRepo = get(), deviceAuth = get(), userLists = get(), historySync = get(), anilist = get(), mal = get(), history = get(), householdProfiles = get()) }
    viewModel { LiveTvViewModel(dao = get()) }
    viewModel { SplashViewModel(appVersionClient = get()) }
    viewModel { PlayAnimeViewModel(watchHistoryRepository = get(), historySync = get()) }
    viewModel { DetailViewModel(repo = get(), lists = get(), trailers = get()) }
    viewModel { CategoriesViewModel(repo = get()) }
    viewModel { SearchViewModel(repo = get()) }
    viewModel { DeviceLoginViewModel(repo = get()) }
    viewModel { CastDetailViewModel(repo = get(), bookmarkRepo = get()) }
    viewModel {
        BookmarkViewModel(
            lists = get(),
            oldBookmarks = get(),
            profiles = get(),
            engine = get(),
            characterRepo = get(),
            channelDao = get()
        )
    }
    viewModel { NewsViewModel(get()) }
}

val firebaseModule = module {
    single<FirebaseDatabase> {
        FirebaseDatabase.getInstance("https://sozo-app-a36e6-default-rtdb.asia-southeast1.firebasedatabase.app/")
    }
    single { FirebaseService(get()) }
}
