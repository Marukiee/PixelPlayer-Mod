package com.lostf1sh.pixelplayeross.data.remote

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** The `server` field of the player's hello: only an address and a user name, and only what passes the checks. */
class RemoteServerInfoTest {

    @Test
    fun `sends url and user, plus home and cover when set`() {
        val info = RemoteProtocol.serverInfo("https://music.example.com/", " listener ", "http://192.168.1.10:4533", "https://covers.example.com")!!
        assertThat(info.getString("url")).isEqualTo("https://music.example.com")
        assertThat(info.getString("user")).isEqualTo("listener")
        assertThat(info.getString("home")).isEqualTo("http://192.168.1.10:4533")
        assertThat(info.getString("cover")).isEqualTo("https://covers.example.com")
        assertThat(info.keys().asSequence().toSet()).containsExactly("url", "user", "home", "cover")
    }

    @Test
    fun `leaves out an empty home and cover`() {
        val info = RemoteProtocol.serverInfo("http://music.example.com:4533", "listener", "", "")!!
        assertThat(info.has("home")).isFalse()
        assertThat(info.has("cover")).isFalse()
    }

    @Test
    fun `a cover over plain http is left out`() {
        val info = RemoteProtocol.serverInfo("https://music.example.com", "listener", null, "http://covers.example.com")!!
        assertThat(info.has("cover")).isFalse()
    }

    @Test
    fun `nothing without an address or a user`() {
        assertThat(RemoteProtocol.serverInfo(null, "listener", null, null)).isNull()
        assertThat(RemoteProtocol.serverInfo("", "listener", null, null)).isNull()
        assertThat(RemoteProtocol.serverInfo("https://music.example.com", null, null, null)).isNull()
        assertThat(RemoteProtocol.serverInfo("https://music.example.com", "  ", null, null)).isNull()
    }

    @Test
    fun `never an address with a login, query or fragment in it`() {
        assertThat(RemoteProtocol.serverInfo("https://listener:secret@music.example.com", "listener", null, null)).isNull()
        assertThat(RemoteProtocol.serverInfo("https://music.example.com/rest?u=listener&t=abc&s=def", "listener", null, null)).isNull()
        assertThat(RemoteProtocol.serverInfo("https://music.example.com/#token", "listener", null, null)).isNull()
        val info = RemoteProtocol.serverInfo("https://music.example.com", "listener", "http://a:b@192.168.1.10:4533", "https://music.example.com?t=abc")!!
        assertThat(info.has("home")).isFalse()
        assertThat(info.has("cover")).isFalse()
    }

    @Test
    fun `only http and https, no spaces, control characters or overlong values`() {
        assertThat(RemoteProtocol.serverInfo("ftp://music.example.com", "listener", null, null)).isNull()
        assertThat(RemoteProtocol.serverInfo("music.example.com", "listener", null, null)).isNull()
        assertThat(RemoteProtocol.serverInfo("https://music.example.com/a b", "listener", null, null)).isNull()
        assertThat(RemoteProtocol.serverInfo("https://music.example.com/\u0007", "listener", null, null)).isNull()
        assertThat(RemoteProtocol.serverInfo("https://music.example.com/" + "a".repeat(300), "listener", null, null)).isNull()
        assertThat(RemoteProtocol.serverInfo("https://music.example.com", "a".repeat(101), null, null)).isNull()
        assertThat(RemoteProtocol.serverInfo("https://music.example.com", "list\u0000ener", null, null)).isNull()
    }
}
