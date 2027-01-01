#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
check_dir=$(mktemp -d "${TMPDIR:-/tmp}/sozo-profile-check.XXXXXX")
trap 'rm -rf "$check_dir"' EXIT
swiftc SozoTV/HouseholdProfileSettings.swift Tests/ProfileSettings/main.swift -o "$check_dir/settings"
"$check_dir/settings"
swiftc SozoTV/PlaybackHistoryContext.swift Tests/PlaybackHistory/main.swift -o "$check_dir/history"
"$check_dir/history"
swiftc SozoTV/Models.swift SozoTV/APIClient.swift SozoTV/AuthTransport.swift SozoTV/SessionStore.swift SozoTV/HouseholdProfileSettings.swift SozoTV/AppLanguage.swift Tests/SessionTransportChecks.swift -o "$check_dir/session"
"$check_dir/session"

swiftc SozoTV/Models.swift Tests/ContentContract/main.swift -o "$check_dir/contracts"
"$check_dir/contracts"
swiftc SozoTV/Models.swift SozoTV/PlaybackSourcePolicy.swift SozoTV/AppLanguage.swift Tests/PlaybackSources/main.swift -o "$check_dir/sources"
"$check_dir/sources"
swiftc SozoTV/ProfileRequestState.swift Tests/ProfileRequestChecks.swift -o "$check_dir/requests"
"$check_dir/requests"
swiftc SozoTV/Models.swift SozoTV/APIClient.swift SozoTV/DeviceLinkPolling.swift SozoTV/AppLanguage.swift Tests/DeviceLinkPolling/main.swift -o "$check_dir/polling"
"$check_dir/polling"

swiftc SozoTV/Models.swift SozoTV/PlaybackHistoryContext.swift SozoTV/ContinueWatching.swift Tests/ContinueWatching/main.swift -o "$check_dir/continuing"
"$check_dir/continuing"

swiftc SozoTV/Models.swift SozoTV/PlaybackSourcePolicy.swift SozoTV/EpisodeCatalog.swift SozoTV/PlaybackHistoryContext.swift SozoTV/ContinueWatching.swift SozoTV/WatchHistory.swift SozoTV/AppLanguage.swift Tests/WatchHistory/main.swift -o "$check_dir/watched"
"$check_dir/watched"

swiftc SozoTV/HomeVisit.swift Tests/HomeVisit/main.swift -o "$check_dir/home"
"$check_dir/home"

swiftc SozoTV/Models.swift SozoTV/SourceRouting.swift SozoTV/SourceCatalog.swift SozoTV/AppLanguage.swift Tests/SourceCatalog/main.swift -o "$check_dir/sourceCatalog"
"$check_dir/sourceCatalog"

swiftc SozoTV/Models.swift SozoTV/PlaybackSourcePolicy.swift SozoTV/EpisodeCatalog.swift SozoTV/AppLanguage.swift Tests/EpisodeCatalog/main.swift -o "$check_dir/episodes"
"$check_dir/episodes"

swiftc SozoTV/ProfileScreenState.swift Tests/ProfileScreenState/main.swift -o "$check_dir/screens"
"$check_dir/screens"
swiftc SozoTV/SidecarSubtitles.swift Tests/SidecarSubtitles/main.swift -o "$check_dir/captions"
"$check_dir/captions"

swiftc SozoTV/CatalogPagination.swift Tests/CatalogPagination/main.swift -o "$check_dir/pages"
"$check_dir/pages"

swiftc SozoTV/ProfileColorContrast.swift Tests/ProfileColorContrast/main.swift -o "$check_dir/contrast"
"$check_dir/contrast"

swiftc -parse-as-library SozoTV/BoundedArtworkData.swift Tests/ArtworkData/main.swift -o "$check_dir/artwork"
"$check_dir/artwork"

swiftc SozoTV/HLSPlaylistRelay.swift Tests/HLSPlaylistRelay/main.swift -o "$check_dir/hlsRelay"
"$check_dir/hlsRelay"

swiftc -D SOZO_DEVICE_RESOLVERS SozoTV/Models.swift SozoTV/APIClient.swift SozoTV/ResolverFetch.swift SozoTV/SourceRuntime.swift SozoTV/DeviceResolvers.swift SozoTV/SourceRouting.swift SozoTV/AppLanguage.swift SozoTV/SourceReason.swift Tests/SourceResolver/main.swift -o "$check_dir/resolver"
"$check_dir/resolver" Tests/SourceResolver

swiftc -D SOZO_DEVICE_RESOLVERS SozoTV/Models.swift SozoTV/APIClient.swift SozoTV/AuthTransport.swift SozoTV/SessionStore.swift SozoTV/HouseholdProfileSettings.swift SozoTV/PlaybackSourcePolicy.swift SozoTV/ResolverFetch.swift SozoTV/SourceRuntime.swift SozoTV/DeviceResolvers.swift SozoTV/SourceRouting.swift SozoTV/SourceCatalog.swift SozoTV/MediaLanguages.swift SozoTV/SourceContent.swift SozoTV/AppLanguage.swift SozoTV/SourceReason.swift Tests/SourceContent/main.swift -o "$check_dir/content"
"$check_dir/content"

swiftc SozoTV/Models.swift SozoTV/PlaybackSourcePolicy.swift SozoTV/PlaybackLadder.swift SozoTV/AppLanguage.swift Tests/PlaybackLadder/main.swift -o "$check_dir/ladder"
"$check_dir/ladder"

swiftc SozoTV/AppLanguage.swift Tests/AppLanguage/main.swift -o "$check_dir/language"
"$check_dir/language"

swiftc SozoTV/Models.swift SozoTV/PlayerOffers.swift Tests/PlayerOffers/main.swift -o "$check_dir/offers"
"$check_dir/offers"

swiftc SozoTV/Models.swift SozoTV/AppLanguage.swift SozoTV/SidecarSubtitles.swift SozoTV/PlaybackSourcePolicy.swift SozoTV/SubtitleSearch.swift Tests/SubtitleSearch/main.swift -o "$check_dir/subtitles"
"$check_dir/subtitles"

swiftc SozoTV/SavedTitles.swift Tests/SavedTitles/main.swift -o "$check_dir/saved"
"$check_dir/saved"

python3 scripts/check-localization.py
