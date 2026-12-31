import Foundation

precondition(AppLanguage.resolve(chosen: nil, preferred: ["ru-RU", "en-US"]) == "ru")
precondition(AppLanguage.resolve(chosen: nil, preferred: ["ja-JP", "pt-BR", "en-US"]) == "pt", "The first language the app has")
precondition(AppLanguage.resolve(chosen: nil, preferred: ["ja-JP"]) == "en" && AppLanguage.resolve(chosen: nil, preferred: []) == "en")
precondition(AppLanguage.resolve(chosen: "uz", preferred: ["ru-RU"]) == "uz" && AppLanguage.resolve(chosen: "xx", preferred: ["ru-RU"]) == "ru")
print("PASS: the chosen language wins, then the Apple TV's, then English")

let suite = "sozo.check.language", defaults = UserDefaults(suiteName: suite)!
defaults.removePersistentDomain(forName: suite)
func stored() -> [String]? { defaults.persistentDomain(forName: suite)?["AppleLanguages"] as? [String] }
AppLanguage.choose("uz", defaults: defaults)
precondition(defaults.string(forKey: AppLanguage.key) == "uz" && stored()?.first == "uz" && stored()?.filter { $0 == "uz" }.count == 1)
AppLanguage.choose("ru", defaults: defaults)
precondition(stored()?.first == "ru" && stored()?.contains("uz") == false, "An earlier choice must not stay in the list: \(stored() ?? [])")
AppLanguage.choose(nil, defaults: defaults)
precondition(defaults.string(forKey: AppLanguage.key) == nil && stored() == nil, "Automatic gives the list back to the Apple TV")
AppLanguage.choose("klingon", defaults: defaults)
precondition(defaults.string(forKey: AppLanguage.key) == nil && stored() == nil)
defaults.removePersistentDomain(forName: suite)
precondition(AppLanguage.name(of: "de", in: Locale(identifier: "en")) == "German" && AppLanguage.name(of: "xx", in: Locale(identifier: "en")) == nil)
precondition(AppLanguage.name(of: "uz", in: Locale(identifier: "uz")) == "O‘zbekcha" && AppLanguage.name(of: "ru", in: Locale(identifier: "uz")) == "Ruscha")
print("PASS: the choice is kept for this app and taken back by Automatic")
