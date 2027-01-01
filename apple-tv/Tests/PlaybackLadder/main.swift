import Foundation

func link(_ name: String, quality: String = "720p") -> VideoSource {
    VideoSource(quality: quality, videoUrl: "https://media.test/\(name).m3u8", type: "hls", isDefault: nil, headers: nil)
}
let a = link("a", quality: "1080p"), b = link("b"), c = link("c", quality: "480p"), d = link("d", quality: "360p")

var ladder = PlaybackLadder(links: [a, b, c, d])
precondition(ladder.next(after: a, failure: .expired, playedSeconds: 0) == .play(b))
precondition(ladder.next(after: b, failure: .timedOut, playedSeconds: 5) == .play(c))
precondition(ladder.next(after: c, failure: .generic, playedSeconds: 0) == .resolveAgain, "Three links are enough waiting before a fresh resolve")
let a2 = link("a2", quality: "1080p"), c2 = link("c2", quality: "480p")
precondition(ladder.adopt([a2, c2], after: c) == .play(c2), "The fresh links start from the quality the viewer had")
precondition(ladder.next(after: c2, failure: .blocked, playedSeconds: 0) == .play(a2))
precondition(ladder.next(after: a2, failure: .blocked, playedSeconds: 0) == .giveUp, "One fresh resolve, then the error")
print("PASS: next link, one fresh resolve, then the error")

var picked = PlaybackLadder(links: [a, b, c])
precondition(picked.next(after: c, failure: .missing, playedSeconds: 0) == .play(a), "Starting from a lower choice still tries the others")

var single = PlaybackLadder(links: [a])
precondition(single.next(after: a, failure: .missing, playedSeconds: 0) == .resolveAgain)
precondition(single.adopt([a], after: a) == .giveUp, "The same missing file is not played twice")
var flaky = PlaybackLadder(links: [a])
precondition(flaky.next(after: a, failure: .stalled, playedSeconds: 0) == .resolveAgain)
precondition(flaky.adopt([a], after: a) == .play(a), "After a stall the same address is worth one more try")
precondition(flaky.next(after: a, failure: .stalled, playedSeconds: 0) == .giveUp)
var emptied = PlaybackLadder(links: [a])
precondition(emptied.next(after: a, failure: .expired, playedSeconds: 0) == .resolveAgain && emptied.adopt([], after: a) == .giveUp)
print("PASS: a dead address is not repeated and an empty answer ends the search")

var offline = PlaybackLadder(links: [a, b])
precondition(offline.next(after: a, failure: .offline, playedSeconds: 900) == .giveUp, "Without internet no other link can help")
var wrongKind = PlaybackLadder(links: [a, b])
precondition(wrongKind.next(after: a, failure: .unsupported, playedSeconds: 0) == .play(b))
precondition(wrongKind.next(after: b, failure: .insecure, playedSeconds: 0) == .giveUp, "Fresh addresses of the same files would fail the same way")
print("PASS: no pointless attempts without internet or with files of the wrong kind")

var expired = PlaybackLadder(links: [a, b])
precondition(expired.next(after: a, failure: .expired, playedSeconds: 2400) == .resolveAgain, "A link that ran and expired is renewed before switching to another")
precondition(expired.adopt([a2, b], after: a) == .play(a2))
precondition(expired.next(after: a2, failure: .expired, playedSeconds: 2400) == .resolveAgain, "A long film can outlive more than one link")
print("PASS: a link that expires in the middle of a film is renewed")

var unreachable = PlaybackLadder(links: [a, b, c, d])
precondition(unreachable.next(after: a, failure: .stalled, playedSeconds: 1800) == .resolveAgain)
precondition(unreachable.resolveFailed() == .play(b), "In the middle of a film the other links were never tried")
precondition(unreachable.next(after: b, failure: .missing, playedSeconds: 0) == .play(c))
precondition(unreachable.next(after: c, failure: .missing, playedSeconds: 0) == .giveUp, "and the source is not asked again and again")
var spent = PlaybackLadder(links: [a])
precondition(spent.next(after: a, failure: .missing, playedSeconds: 0) == .resolveAgain && spent.resolveFailed() == .giveUp)
print("PASS: when the source does not answer, the links not tried yet are still used")

precondition(PlaybackPosition.kept(current: 812.5, lastSeen: 810, resumingTo: nil) == 812.5)
precondition(PlaybackPosition.kept(current: 0, lastSeen: 810, resumingTo: nil) == 810, "A failed item reports 0")
precondition(PlaybackPosition.kept(current: .nan, lastSeen: 810, resumingTo: nil) == 810)
precondition(PlaybackPosition.kept(current: 0, lastSeen: 0, resumingTo: 1200) == 1200, "The first seek had not landed yet")
precondition(PlaybackPosition.kept(current: 0, lastSeen: nil, resumingTo: nil) == 0)
precondition(PlaybackPosition.kept(current: nil, lastSeen: nil, resumingTo: nil) == nil)
precondition(!PlaybackPosition.landed(seekFinished: false, at: 0), "Nothing loaded at the saved place, so it is still the place to go to")
precondition(PlaybackPosition.landed(seekFinished: false, at: 300) && PlaybackPosition.landed(seekFinished: true, at: 0), "The viewer jumped elsewhere, or the jump is done")
precondition(PlaybackPosition.milliseconds(812.5) == 812_500 && PlaybackPosition.milliseconds(nil) == nil && PlaybackPosition.milliseconds(-1) == nil && PlaybackPosition.milliseconds(.infinity) == nil)
print("PASS: the place in the film survives a failed link")

func voiced(_ name: String, _ audio: String, quality: String = "720p") -> VideoSource {
    VideoSource(quality: quality, videoUrl: "https://media.test/\(name).m3u8", type: "hls", isDefault: nil, headers: nil, audio: audio)
}
let sub = voiced("sub", "sub"), dub = voiced("dub", "dub"), lowDub = voiced("dub480", "dub", quality: "480p")
var dubbed = PlaybackLadder(links: [sub, dub, lowDub])
precondition(dubbed.next(after: dub, failure: .missing, playedSeconds: 0) == .play(lowDub), "The same voice in a lower quality comes before another voice")
var renewed = PlaybackLadder(links: [sub, dub])
precondition(renewed.next(after: dub, failure: .expired, playedSeconds: 900) == .resolveAgain)
precondition(renewed.adopt([voiced("s2", "sub"), voiced("d2", "dub", quality: "480p")], after: dub) == .play(voiced("d2", "dub", quality: "480p")))
print("PASS: a broken link is replaced by one in the same voice")
