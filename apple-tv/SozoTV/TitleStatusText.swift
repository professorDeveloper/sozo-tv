import SwiftUI

extension TitleStatus {
    var title: LocalizedStringKey {
        switch self {
        case .watching: "Watching"
        case .watchLater: "Watch later"
        case .watched: "Watched"
        case .dropped: "Dropped"
        }
    }
    var addedNotice: String {
        switch self {
        case .watching: localized("Added to Watching")
        case .watchLater: localized("Added to Watch later")
        case .watched: localized("Marked as watched")
        case .dropped: localized("Moved to Dropped")
        }
    }
}
