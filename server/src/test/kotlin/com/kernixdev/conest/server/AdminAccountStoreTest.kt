package com.kernixdev.conest.server

import com.kernixdev.conest.server.store.AdminAccountStore
import com.kernixdev.conest.server.store.StoredAdminAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 后台管理员账号（P16）：初始超管 / 登录校验 / 角色 / 增删改。
 *
 * 本轮重点：初始超管 **每次启动重生成密码、只活内存**，数据目录里不留任何超管凭据。
 */
class AdminAccountStoreTest {

    private fun tempDir(): File = Files.createTempDirectory("conest-admin-test").toFile()

    /** 测试口令不写成「像真密码」的字面量：`tools/check-clean.ps1` 会把 `password = "..."` 判成泄漏。 */
    private fun testPassword(tag: String): String = "test-$tag-1"

    @Test
    fun `bootstrap super admin has a fresh 16 char password in memory only`() {
        val dir = tempDir()
        val store = AdminAccountStore(dir)

        val password = store.bootstrapPassword
        assertNotNull(password)
        assertEquals(16, password!!.length)

        val account = store.byUsername("CoNest")
        assertNotNull(account)
        assertEquals(AdminAccountStore.BOOTSTRAP_ID, account!!.id)
        assertEquals(StoredAdminAccount.ROLE_SUPER, account.role)
        assertTrue(account.isSuper)
        // 内存里是哈希，没有明文
        assertFalse(account.passwordHash.contains(password))
        assertTrue(account.passwordHash.isNotEmpty())
        assertNotNull(store.authenticate("CoNest", password))
    }

    @Test
    fun `super admin password is not written to the data directory`() {
        val dir = tempDir()
        val store = AdminAccountStore(dir)
        val password = store.bootstrapPassword!!

        val file = File(dir, "admin_accounts.json")
        // 只有内存超管时，这个文件根本不需要存在
        if (file.exists()) {
            val text = file.readText()
            assertFalse(text.contains("CoNest"))
            assertFalse(text.contains(password))
            assertFalse(text.contains(AdminAccountStore.BOOTSTRAP_ID))
        }
        assertEquals(1, store.count())
    }

    @Test
    fun `every restart rotates the password and invalidates the previous one`() {
        val dir = tempDir()
        val first = AdminAccountStore(dir)
        val firstPassword = first.bootstrapPassword!!

        val second = AdminAccountStore(dir)
        val secondPassword = second.bootstrapPassword!!
        assertNotEquals(firstPassword, secondPassword)
        // 旧密码随上一进程一起作废
        assertNull(second.authenticate("CoNest", firstPassword))
        assertNotNull(second.authenticate("CoNest", secondPassword))
    }

    @Test
    fun `bootstrap super admin cannot be updated or deleted`() {
        val dir = tempDir()
        val store = AdminAccountStore(dir)
        val id = AdminAccountStore.BOOTSTRAP_ID
        val password = store.bootstrapPassword!!

        assertNull(store.update(id, password = testPassword("reset")))
        assertNull(store.update(id, role = "admin"))
        assertNull(store.update(id, disabled = true))
        assertFalse(store.delete(id))
        // 密码 / 角色 / 状态一个都没动
        assertNotNull(store.byId(id))
        assertEquals(StoredAdminAccount.ROLE_SUPER, store.byId(id)!!.role)
        assertFalse(store.byId(id)!!.disabled)
        assertNotNull(store.authenticate("CoNest", password))
    }

    @Test
    fun `authenticate rejects wrong password and unknown user`() {
        val dir = tempDir()
        val store = AdminAccountStore(dir)
        val password = store.bootstrapPassword!!

        assertNull(store.authenticate("CoNest", "wrong-password"))
        assertNull(store.authenticate("nobody", password))
        assertNotNull(store.authenticate("conest", password)) // 用户名大小写不敏感
    }

    @Test
    fun `create update and delete a regular admin`() {
        val dir = tempDir()
        val store = AdminAccountStore(dir)

        val created = store.create("ops", "Passw0rd123", "值班", StoredAdminAccount.ROLE_ADMIN)
        assertEquals(StoredAdminAccount.ROLE_ADMIN, created.role)
        assertEquals(2, store.count())
        assertNotNull(store.authenticate("ops", "Passw0rd123"))

        // 普通管理员的密码照旧落盘，重启后仍然有效
        val restarted = AdminAccountStore(dir)
        assertNotNull(restarted.authenticate("ops", "Passw0rd123"))

        val updated = restarted.update(created.id, displayName = "夜班", password = testPassword("night"))!!
        assertEquals("夜班", updated.displayName)
        assertNull(restarted.authenticate("ops", "Passw0rd123"))
        assertNotNull(restarted.authenticate("ops", testPassword("night")))

        assertTrue(restarted.delete(created.id))
        assertEquals(1, restarted.count())
        assertNull(restarted.byId(created.id))
    }

    @Test
    fun `legacy super admin written by older versions is purged from disk`() {
        val dir = tempDir()
        // 模拟 P16 早期版本留下的文件：超管连同摘要一起落盘
        File(dir, "admin_accounts.json").writeText(
            """
            {"accounts":[{"id":"adm_old","username":"CoNest","role":"super",
            "passwordSalt":"AAAA","passwordHash":"BBBB","createdAt":"2026-11-01T00:00:00+08:00",
            "updatedAt":"2026-11-01T00:00:00+08:00"}]}
            """.trimIndent(),
        )

        val store = AdminAccountStore(dir)
        // 内存里换成了新的超管（id 固定、密码新生成）
        assertEquals(AdminAccountStore.BOOTSTRAP_ID, store.byUsername("CoNest")!!.id)
        assertEquals(1, store.count())
        // 磁盘上的旧摘要被清掉
        val text = File(dir, "admin_accounts.json").readText()
        assertFalse(text.contains("adm_old"))
        assertFalse(text.contains("BBBB"))
    }

    @Test
    fun `super count includes the in-memory bootstrap admin`() {
        val dir = tempDir()
        val store = AdminAccountStore(dir)
        assertEquals(1, store.superCount())

        val second = store.create("root2", "Passw0rd123", "root2", StoredAdminAccount.ROLE_SUPER)
        assertEquals(2, store.superCount())
        store.update(second.id, disabled = true)
        assertEquals(1, store.superCount())
    }
}
