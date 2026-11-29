import Foundation
import Security

/// 위치 업로드용 JWT 를 Keychain 에 보관. 토큰 값은 로그에 남기지 않는다
final class TokenStore {

    static let shared = TokenStore()

    private static let service = "com.ourtoday.auth"
    private static let accessAccount = "access"
    private static let refreshAccount = "refresh"

    private init() {}

    /// 토큰 세대. 웹에서 새 토큰이 오거나 로그아웃하면 올라간다.
    /// 진행 중이던 갱신(refresh)이 늦게 끝나도 세대가 바뀌었으면 저장하지 않아,
    /// 로그아웃한 토큰이 되살아나거나 다른 계정 토큰을 덮어쓰지 않게 한다
    private let lock = NSLock()
    private var generationValue = 0

    var generation: Int {
        lock.lock(); defer { lock.unlock() }
        return generationValue
    }

    var access: String? { read(Self.accessAccount) }
    var refresh: String? { read(Self.refreshAccount) }

    /// 웹에서 받은 토큰으로 덮어쓴다 (세대 증가)
    func save(access: String, refresh: String) {
        lock.lock(); defer { lock.unlock() }
        generationValue += 1
        write(access, account: Self.accessAccount)
        write(refresh, account: Self.refreshAccount)
    }

    /// 갱신 결과 저장. 갱신을 시작한 뒤 세대가 바뀌었으면(로그아웃·새 로그인) 버리고 false
    @discardableResult
    func saveIfCurrent(generation expected: Int, access: String, refresh: String) -> Bool {
        lock.lock(); defer { lock.unlock() }
        guard generationValue == expected else { return false }
        write(access, account: Self.accessAccount)
        write(refresh, account: Self.refreshAccount)
        return true
    }

    /// 로그아웃 시 호출 (세대 증가)
    func clear() {
        lock.lock(); defer { lock.unlock() }
        generationValue += 1
        delete(Self.accessAccount)
        delete(Self.refreshAccount)
    }

    private func baseQuery(_ account: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: Self.service,
            kSecAttrAccount as String: account,
        ]
    }

    private func read(_ account: String) -> String? {
        var query = baseQuery(account)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: AnyObject?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private func write(_ value: String, account: String) {
        delete(account)
        var query = baseQuery(account)
        query[kSecValueData as String] = Data(value.utf8)
        // 백그라운드(잠금 상태) 업로드에서도 읽을 수 있어야 함. 기기 밖으로는 안 나감
        query[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(query as CFDictionary, nil)
    }

    private func delete(_ account: String) {
        SecItemDelete(baseQuery(account) as CFDictionary)
    }
}
