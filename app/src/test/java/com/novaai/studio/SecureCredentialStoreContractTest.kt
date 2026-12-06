package com.novaai.studio

import org.junit.Assert.assertTrue
import org.junit.Test

class SecureCredentialStoreContractTest {
    @Test fun exposesSaveReadAndClearOperations() {
        val methods = SecureCredentialStore::class.java.declaredMethods.map { it.name }.toSet()
        assertTrue(methods.contains("save"))
        assertTrue(methods.contains("read"))
        assertTrue(methods.contains("clear"))
    }
}
