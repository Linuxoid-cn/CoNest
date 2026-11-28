package com.kernixdev.conest.server

import com.kernixdev.conest.server.store.AdminAccountStore
import com.kernixdev.conest.server.store.StoredAdminAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 后台管理员账号（P16）：初始超管 / 登录校验 / 角色 / 增删改。
 *
 * 这一层是「账号密码登录」的地基，出问题就等于后台门没锁，所以单独测。
 */
class AdminAccountStoreTest {

    private fun tempDir(): File = Files.createTempDirectory("conest-admin-test").toFile()

    @Test
    fun `bootstrap creates CoNest super admin with a 16 char password`() {
        val dir = tempDir()
        val store = AdminAccountStore(dir)

        assertTrue(store.ensureBootstrap())
        val password = store.bootstrapPassword
        assertNotNull(password)
        assertEquals(16, password!!.length)

        val account = store.byUsername("CoNest")
        assertNotNull(account)
        assertEquals(StoredAdminAccount.ROLE_SUPER, account!!.role)
        assertTrue(account.isSuper)
        // 库里只有哈希，没有明文
        assertFalse(account.passwordHash.contains(password))
        assertTrue(account.passwordHash.isNotEmpty())
    }

    @Test
    fun `bootstrap is idempotent and does not print password twice`() {
        val dir = tempDir()
        val first = AdminAccountStore(dir)
        assertTrue(first.ensureBootstrap())
        val password = first.bootstrapPassword!!

        val second = AdminAccountStore(dir)
        assertFalse(second.ensureBootstrap())
        assertNull(second.bootstrapPassword)
        // 重启后旧密码仍然可用
        assertNotNull(second.authenticate("CoNest", password))
    }

    @Test
    fun `authenticate rejects wrong password and disabled account`() {
        val dir = tempDir()
        val store = AdminAccountStore(dir)
        store.ensureBootstrap()
        val password = store.bootstrapPassword!!

        assertNull(store.authenticate("CoNest", "wrong-password"))
        assertNull(store.authenticate("nobody", password))
        assertNotNull(store.authenticate("conest", password)) // 用户名大小写不敏感

        val id = store.byUsername("CoNest")!!.id
        store.update(id, disabled = true)
        assertNull(store.authenticate("CoNest", password))
    }

    @Test
    fun `create update and delete a regular admin`() {
        val dir = tempDir()
        val store = AdminAccountStore(dir)
        store.ensureBootstrap()

        val created = store.create("ops", "Passw0rd123", "值班", StoredAdminAccount.ROLE_ADMIN)
        assertEquals(StoredAdminAccount.ROLE_ADMIN, created.role)
        assertEquals(2, store.count())
        assertNotNull(store.authenticate("ops", "Passw0rd123"))

        val updated = store.update(created.id, displayName = "夜班", password = "NewPass123456")!!
        assertEquals("夜班", updated.displayName)
        assertNull(store.authenticate("ops", "Passw0rd123"))
        assertNotNull(store.authenticate("ops", "NewPass123456"))

        assertTrue(store.delete(created.id))
        assertEquals(1, store.count())
        assertNull(store.byId(created.id))
    }

    @Test
    fun `super count tracks only enabled super admins`() {
        val dir = tempDir()
        val store = AdminAccountStore(dir)
        store.ensureBootstrap()
        assertEquals(1, store.superCount())

        val second = store.create("root2", "Passw0rd123", "root2", StoredAdminAccount.ROLE_SUPER)
        assertEquals(2, store.superCount())
        store.update(second.id, disabled = true)
        assertEquals(1, store.superCount())
    }
}
