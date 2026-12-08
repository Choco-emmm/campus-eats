package com.campuseats.release

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class VersionPropertiesTest {

    @Test
    fun `reads version code name and minSdk from properties text`() {
        val version = VersionProperties.parse(
            """
            # 注释行与空行应被忽略
            VERSION_CODE=12
            VERSION_NAME=0.4.1
            MIN_SDK=29
            """.trimIndent(),
        )

        assertThat(version).isEqualTo(VersionInfo(versionCode = 12, versionName = "0.4.1", minSdk = 29))
    }

    @Test
    fun `rejects properties without a numeric version code`() {
        val failure = assertThrows(IllegalArgumentException::class.java) {
            VersionProperties.parse("VERSION_NAME=0.4.1\nMIN_SDK=29")
        }

        assertThat(failure).hasMessageThat().contains("VERSION_CODE")
    }

    @Test
    fun `rejects properties with a non numeric version code`() {
        val failure = assertThrows(IllegalArgumentException::class.java) {
            VersionProperties.parse("VERSION_CODE=next\nVERSION_NAME=0.4.1\nMIN_SDK=29")
        }

        assertThat(failure).hasMessageThat().contains("VERSION_CODE")
    }
}
