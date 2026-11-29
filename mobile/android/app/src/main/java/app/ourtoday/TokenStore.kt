package app.ourtoday

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * 네이티브 업로드용 액세스/리프레시 토큰 보관 (EncryptedSharedPreferences). 값은 로그에 남기지 않음.
 * 사용 전 init(context) 필요 (LocationEngine.init 이 호출)
 */
object TokenStore {

    private const val FILE = "location_tokens"
    private const val KEY_ACCESS = "access"
    private const val KEY_REFRESH = "refresh"

    @Volatile private var prefs: SharedPreferences? = null

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val app = context.applicationContext
        prefs = try {
            open(app)
        } catch (_: Exception) {
            // 키스토어 손상(드묾): 암호화 파일을 지우고 한 번 재시도. 그래도 실패하면 보관 불가(null) → 토큰 없음으로 동작
            try {
                app.deleteSharedPreferences(FILE)
                open(app)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun open(app: Context): SharedPreferences {
        val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedSharedPreferences.create(
            app, FILE, key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    /**
     * 토큰 세대. 웹에서 새 토큰이 오거나 로그아웃하면 올라간다.
     * 진행 중이던 갱신이 늦게 끝나도 세대가 바뀌었으면 저장·삭제하지 않아,
     * 로그아웃한 토큰이 되살아나거나 새로 로그인한 계정 토큰이 지워지지 않게 한다
     */
    @Volatile private var generationValue = 0
    val generation: Int get() = generationValue

    val access: String? get() = read(KEY_ACCESS)
    val refresh: String? get() = read(KEY_REFRESH)

    private fun read(key: String): String? =
        try { prefs?.getString(key, null)?.takeIf { it.isNotEmpty() } } catch (_: Exception) { null }

    /** 웹에서 받은 토큰으로 덮어쓴다 (세대 증가) */
    @Synchronized
    fun save(access: String, refresh: String) {
        generationValue++
        write(access, refresh)
    }

    /** 갱신 결과 저장. 갱신을 시작한 뒤 세대가 바뀌었으면 버리고 false */
    @Synchronized
    fun saveIfCurrent(expected: Int, access: String, refresh: String): Boolean {
        if (generationValue != expected) return false
        write(access, refresh)
        return true
    }

    /** 로그아웃 시 호출 (세대 증가) */
    @Synchronized
    fun clear() {
        generationValue++
        wipe()
    }

    /** 갱신 거부로 인한 삭제. 그 사이 새 토큰이 왔으면(세대 변경) 지우지 않음 */
    @Synchronized
    fun clearIfCurrent(expected: Int) {
        if (generationValue != expected) return
        generationValue++
        wipe()
    }

    private fun write(access: String, refresh: String) {
        try {
            prefs?.edit { putString(KEY_ACCESS, access); putString(KEY_REFRESH, refresh) }
        } catch (_: Exception) {
        }
    }

    private fun wipe() {
        try { prefs?.edit { clear() } } catch (_: Exception) { }
    }
}
