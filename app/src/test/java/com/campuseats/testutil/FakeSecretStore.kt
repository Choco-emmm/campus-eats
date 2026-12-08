package com.campuseats.testutil

import com.campuseats.parser.SecretStore

/** 内存版密钥端口：替代真机 Keystore，JVM 单测不触碰 AndroidKeyStore。 */
class FakeSecretStore(var value: String? = null) : SecretStore {
    var cleared: Boolean = false
        private set

    override fun read(): String? = value

    override fun write(value: String) {
        this.value = value
        cleared = false
    }

    override fun clear() {
        value = null
        cleared = true
    }
}
