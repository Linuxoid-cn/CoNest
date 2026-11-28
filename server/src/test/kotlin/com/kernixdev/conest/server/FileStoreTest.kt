package com.kernixdev.conest.server

import com.kernixdev.conest.server.http.ApiCodes
import com.kernixdev.conest.server.http.ApiException
import com.kernixdev.conest.server.store.FileStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 文件直传（P15/P16）：开票 → 上传 → 带签名读回；越权与超限必须被拒。
 */
class FileStoreTest {

    private fun store(): FileStore {
        val dir = Files.createTempDirectory("conest-file-test").toFile()
        return FileStore(dir, ByteArray(32) { it.toByte() })
    }

    @Test
    fun `ticket then upload then read with signature`() {
        val files = store()
        val ticket = files.issueTicket("a@b.com", "receipt.png", "image/png", 1024, "expense_attachment")
        assertEquals("file_", ticket.id.take(5))
        assertFalse(ticket.uploaded)

        val bytes = ByteArray(1024) { (it % 251).toByte() }
        val stored = files.putBytes(ticket.id, "a@b.com", bytes)
        assertTrue(stored.uploaded)
        assertEquals(1024L, stored.sizeBytes)
        assertArrayEquals(bytes, files.bytesOf(ticket.id))

        val path = files.publicPath(ticket.id)
        assertTrue(path.startsWith("/api/v1/files/"))
        val sig = path.substringAfter("sig=").substringBefore("&")
        assertTrue(files.verifyEncodedSignature(ticket.id, sig))
        assertFalse(files.verifyEncodedSignature(ticket.id, sig.dropLast(2) + "00"))
    }

    @Test
    fun `only the ticket owner can upload`() {
        val files = store()
        val ticket = files.issueTicket("a@b.com", "x.png", "image/png", 10, "avatar")
        val error = runCatching { files.putBytes(ticket.id, "other@b.com", ByteArray(10)) }.exceptionOrNull()
        assertTrue(error is ApiException)
        assertEquals(ApiCodes.FORBIDDEN, (error as ApiException).code)
    }

    @Test
    fun `size limits are enforced on issue and on upload`() {
        val files = store()

        val tooBig = runCatching {
            files.issueTicket("a@b.com", "big.bin", "application/octet-stream", FileStore.MAX_BYTES + 1, "avatar")
        }.exceptionOrNull()
        assertTrue(tooBig is ApiException)
        assertEquals(ApiCodes.UPLOAD_TICKET_INVALID, (tooBig as ApiException).code)

        val empty = runCatching {
            files.issueTicket("a@b.com", "empty.bin", "application/octet-stream", 0, "avatar")
        }.exceptionOrNull()
        assertTrue(empty is ApiException)

        val ticket = files.issueTicket("a@b.com", "ok.bin", "application/octet-stream", 8, "avatar")
        val uploadTooBig = runCatching {
            files.putBytes(ticket.id, "a@b.com", ByteArray((FileStore.MAX_BYTES + 1).toInt()))
        }.exceptionOrNull()
        assertTrue(uploadTooBig is ApiException)
    }

    @Test
    fun `delete removes metadata and bytes`() {
        val files = store()
        val ticket = files.issueTicket("a@b.com", "x.png", "image/png", 4, "avatar")
        files.putBytes(ticket.id, "a@b.com", ByteArray(4))
        assertNotNull(files.bytesOf(ticket.id))
        files.delete(ticket.id)
        assertNull(files.find(ticket.id))
        assertNull(files.bytesOf(ticket.id))
    }
}
