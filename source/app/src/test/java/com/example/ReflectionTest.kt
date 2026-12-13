package com.example

import org.junit.Test
import com.google.ai.edge.litertlm.Engine

class ReflectionTest {
    @Test
    fun dumpMethods() {
        val methods = Engine::class.java.methods
        println("=== METHODS START ===")
        for (method in methods) {
            println(method.name)
        }
        println("=== METHODS END ===")
    }
}
