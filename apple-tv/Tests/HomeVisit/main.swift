import Foundation

let shown = Date(timeIntervalSince1970: 1_000_000)
let visit = HomeVisit(scope: "adult", source: "one", at: shown)
precondition(visit.stillHolds(scope: "adult", source: "one", now: shown + 60), "Back from a title, Home is as it was left")
precondition(visit.stillHolds(scope: "adult", source: nil, now: shown + 60))
precondition(!visit.stillHolds(scope: "adult", source: "two", now: shown + 60), "Another source was chosen")
precondition(!visit.stillHolds(scope: "kids", source: "one", now: shown + 60))
precondition(!visit.stillHolds(scope: "adult", source: "one", now: shown + HomeVisit.freshFor), "An Apple TV can stay on for days")
precondition(!visit.stillHolds(scope: "adult", source: "one", now: shown - 60), "The clock was set back")
print("PASS: Home loads again only for another profile, another source or after half an hour")
