#if SOZO_DEVICE_RESOLVERS
import Foundation

/// The network side of `dartFetch`. It has its own session and cookie jar, so a source's
/// script can reach neither the Sozo token nor another source's cookies.
final class ResolverFetch: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    struct Request {
        var method = "GET"
        var url: String
        var headers: [String: String] = [:]
        var body: Data?
    }
    struct Reply {
        var status = 0
        var body = Data()
        var headers: [String: String] = [:]
        /// Where the redirects ended, which scripts read as `response.url`.
        var url = ""
        /// Why the source did not answer properly, for the viewer.
        var refusal: String?
    }

    static let maximumBytes = 8 * 1024 * 1024
    static let maximumRedirects = 10
    static let userAgent = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36"
    /// URLSession sets these itself; a script's own value would break decoding or framing.
    private static let reserved: Set<String> = ["host", "content-length", "connection", "accept-encoding", "transfer-encoding"]

    private struct Transfer {
        let host: String
        let completion: (Reply) -> Void
        var data = Data()
        var redirects = 0
        var refusal: String?
    }
    private let lock = NSLock()
    private let checks = DispatchQueue(label: "sozo.resolver.addresses", qos: .userInitiated, attributes: .concurrent)
    private let isPrivate: @Sendable (String) -> Bool
    private var transfers: [Int: Transfer] = [:]
    private var closed = false
    private var session: URLSession!

    init(configuration: URLSessionConfiguration = .ephemeral, isPrivate: @escaping @Sendable (String) -> Bool = PrivateAddress.contains) {
        self.isPrivate = isPrivate
        super.init()
        configuration.timeoutIntervalForRequest = 20
        configuration.timeoutIntervalForResource = 40
        configuration.urlCache = nil
        let callbacks = OperationQueue()
        callbacks.maxConcurrentOperationCount = 1
        session = URLSession(configuration: configuration, delegate: self, delegateQueue: callbacks)
    }

    func send(_ request: Request, completion: @escaping (Reply) -> Void) {
        guard let url = URL(sourceAddress: request.url), let scheme = url.scheme?.lowercased(), ["http", "https"].contains(scheme),
              let host = url.host, !host.isEmpty else {
            completion(Reply(refusal: localized("The source asked for an address that is not a web page."))); return
        }
        checks.async { [self] in
            guard !isPrivate(host) else { completion(Reply(refusal: Self.localNetwork(host))); return }
            let prepared = prepare(request, url: url)
            let task: URLSessionDataTask? = lock.withLock {
                guard !closed else { return nil }
                let task = session.dataTask(with: prepared)
                transfers[task.taskIdentifier] = Transfer(host: host, completion: completion)
                return task
            }
            task?.resume()
        }
    }

    /// Stops every request in flight and refuses new ones.
    func close() {
        lock.withLock { closed = true; transfers = [:] }
        session.invalidateAndCancel()
    }

    private func prepare(_ request: Request, url: URL) -> URLRequest {
        var result = URLRequest(url: url)
        result.httpMethod = request.method
        if !["GET", "HEAD"].contains(request.method) { result.httpBody = request.body }
        for (name, value) in request.headers where !Self.reserved.contains(name.lowercased()) {
            guard !(name + value).contains(where: { $0.isNewline }) else { continue }
            result.setValue(value, forHTTPHeaderField: name)
        }
        if result.value(forHTTPHeaderField: "User-Agent") == nil { result.setValue(Self.userAgent, forHTTPHeaderField: "User-Agent") }
        // URLSession drops a script's Cookie header once its jar holds one for the site.
        guard let explicit = result.value(forHTTPHeaderField: "Cookie") else { return result }
        let stored = (session.configuration.httpCookieStorage?.cookies(for: url) ?? []).map { "\($0.name)=\($0.value)" }
        result.setValue((stored + [explicit]).joined(separator: "; "), forHTTPHeaderField: "Cookie")
        result.httpShouldHandleCookies = false
        return result
    }

    /// URLSession skips this for a request that brought its own Cookie header.
    private func storeCookies(_ response: URLResponse) {
        guard let http = response as? HTTPURLResponse, let url = http.url, let headers = http.allHeaderFields as? [String: String] else { return }
        session.configuration.httpCookieStorage?.setCookies(HTTPCookie.cookies(withResponseHeaderFields: headers, for: url), for: url, mainDocumentURL: nil)
    }

    private static func localNetwork(_ host: String) -> String { localized("\(host) is on the local network and was not opened.") }

    // MARK: URLSession callbacks

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        storeCookies(response)
        // Same rule as the phone: a POST is followed only on 303, so the script sees `location` itself.
        let method = task.originalRequest?.httpMethod ?? "GET"
        guard ["GET", "HEAD"].contains(method) || (method == "POST" && response.statusCode == 303) else { completionHandler(nil); return }
        let hops = lock.withLock { () -> Int in
            transfers[task.taskIdentifier]?.redirects += 1
            return transfers[task.taskIdentifier]?.redirects ?? 0
        }
        guard hops <= Self.maximumRedirects else { fail(task, localized("The source kept redirecting.")); completionHandler(nil); return }
        guard let url = request.url, ["http", "https"].contains(url.scheme?.lowercased() ?? ""), let host = url.host else {
            fail(task, localized("The source redirected to an address that is not a web page.")); completionHandler(nil); return
        }
        var next = request
        if host != response.url?.host { next.setValue(nil, forHTTPHeaderField: "Cookie") }
        checks.async { [self] in
            guard !isPrivate(host) else { fail(task, Self.localNetwork(host)); completionHandler(nil); return }
            completionHandler(next)
        }
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                    completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        if response.expectedContentLength > Int64(Self.maximumBytes) { failTooLarge(dataTask); completionHandler(.cancel); return }
        storeCookies(response)
        completionHandler(.allow)
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        let size = lock.withLock { () -> Int in
            transfers[dataTask.taskIdentifier]?.data.append(data)
            return transfers[dataTask.taskIdentifier]?.data.count ?? 0
        }
        if size > Self.maximumBytes { failTooLarge(dataTask) }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        guard let transfer = lock.withLock({ transfers.removeValue(forKey: task.taskIdentifier) }) else { return }
        let host = task.currentRequest?.url?.host ?? transfer.host
        guard transfer.refusal == nil, error == nil, let http = task.response as? HTTPURLResponse else {
            transfer.completion(Reply(refusal: transfer.refusal ?? Self.describe(error, host: host))); return
        }
        var headers: [String: String] = [:]
        for (name, value) in http.allHeaderFields { headers["\(name)".lowercased()] = "\(value)" }
        transfer.completion(Reply(status: http.statusCode, body: transfer.data, headers: headers, url: http.url?.absoluteString ?? "",
                                  refusal: Self.refusal(status: http.statusCode, headers: headers, body: transfer.data, host: host)))
    }

    private func fail(_ task: URLSessionTask, _ reason: String) {
        lock.withLock { transfers[task.taskIdentifier]?.refusal = reason }
        task.cancel()
    }
    private func failTooLarge(_ task: URLSessionTask) { fail(task, localized("The source sent far more data than a page should have.")) }

    // MARK: Reasons

    static func refusal(status: Int, headers: [String: String], body: Data, host: String) -> String? {
        // Ordinary pages carry Cloudflare's script too, so a 200 needs the page title itself.
        let marks = status == 200 ? ["<title>Just a moment"] : ["cdn-cgi/challenge-platform", "__cf_chl_"]
        let challenged = headers["cf-mitigated"]?.isEmpty == false
            || ([200, 403, 429, 503].contains(status) && marks.contains { body.prefix(200_000).range(of: Data($0.utf8)) != nil })
        if challenged { return localized("\(host) asks for a check in a web browser, which Apple TV does not have.") }
        switch status {
        case ..<400: return nil
        case 404, 410: return localized("\(host) no longer has this page (\(status)).")
        case 429: return localized("\(host) is limiting requests right now (429).")
        case 500...: return localized("\(host) is having trouble right now (\(status)).")
        default: return localized("\(host) refused the request (\(status)).")
        }
    }

    static func describe(_ error: Error?, host: String) -> String {
        switch (error as? URLError)?.code {
        case .timedOut: return localized("\(host) did not answer in time.")
        case .notConnectedToInternet, .dataNotAllowed: return localized("Apple TV has no internet connection.")
        case .networkConnectionLost: return localized("\(host) closed the connection.")
        case .appTransportSecurityRequiresSecureConnection: return localized("\(host) is only offered without encryption (http), which this app does not open.")
        case .serverCertificateUntrusted, .serverCertificateHasBadDate, .serverCertificateNotYetValid, .serverCertificateHasUnknownRoot:
            return localized("\(host) does not have a valid certificate.")
        default: return localized("\(host) could not be reached.")
        }
    }
}

/// Addresses inside the home network. Scripts are downloaded, so they must not be able to
/// open the router, a NAS or anything else next to the Apple TV.
enum PrivateAddress {
    @Sendable static func contains(_ host: String) -> Bool {
        let name = host.trimmingCharacters(in: CharacterSet(charactersIn: "[].")).lowercased()
        if name.isEmpty || name == "localhost" || [".localhost", ".local", ".internal"].contains(where: name.hasSuffix) { return true }
        var hints = addrinfo()
        hints.ai_socktype = SOCK_STREAM
        var list: UnsafeMutablePointer<addrinfo>?
        // A name that does not resolve is left to fail as an ordinary request.
        guard getaddrinfo(name, nil, &hints, &list) == 0 else { return false }
        defer { freeaddrinfo(list) }
        for entry in sequence(first: list, next: { $0?.pointee.ai_next }) {
            guard let entry, let address = entry.pointee.ai_addr else { break }
            if isPrivate(address) { return true }
        }
        return false
    }

    private static func isPrivate(_ address: UnsafeMutablePointer<sockaddr>) -> Bool {
        switch Int32(address.pointee.sa_family) {
        case AF_INET:
            return address.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { v4 in
                withUnsafeBytes(of: v4.pointee.sin_addr) { isPrivate(v4: Array($0)) }
            }
        case AF_INET6:
            return address.withMemoryRebound(to: sockaddr_in6.self, capacity: 1) { v6 in
                withUnsafeBytes(of: v6.pointee.sin6_addr) { isPrivate(v6: Array($0)) }
            }
        default: return false
        }
    }

    static func isPrivate(v4 b: [UInt8]) -> Bool {
        b[0] == 0 || b[0] == 10 || b[0] == 127 || b[0] >= 224
            || (b[0] == 169 && b[1] == 254) || (b[0] == 172 && (16...31).contains(b[1]))
            || (b[0] == 192 && b[1] == 168) || (b[0] == 100 && (64...127).contains(b[1]))
    }

    static func isPrivate(v6 b: [UInt8]) -> Bool {
        if b[0] == 0xff || (b[0] & 0xfe) == 0xfc || (b[0] == 0xfe && (b[1] & 0xc0) == 0x80) { return true }
        guard b.prefix(10).allSatisfy({ $0 == 0 }) else { return false }
        if b[10] == 0xff && b[11] == 0xff { return isPrivate(v4: Array(b[12...])) }
        // :: and ::1
        return b[10..<15].allSatisfy { $0 == 0 } && b[15] <= 1
    }
}
#endif
