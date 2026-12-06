package org.dsqrwym.localload

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StringResourcesParityTest {
    private fun loadKeys(path: String): Map<String, String> {
        val file = File(path)
        assertTrue(file.exists(), "Missing string resource file: ${file.absolutePath}")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            val name = node.attributes.getNamedItem("name").nodeValue
            val value = node.textContent
            assertTrue(value.isNotBlank(), "Blank value for key '$name' in $path")
            map[name] = value
        }
        return map
    }

    @Test
    fun allThreeLanguagesHaveIdenticalKeys() {
        val en = loadKeys("src/commonMain/composeResources/values/strings.xml")
        val zh = loadKeys("src/commonMain/composeResources/values-zh/strings.xml")
        val es = loadKeys("src/commonMain/composeResources/values-es/strings.xml")

        assertTrue(en.isNotEmpty(), "Expected non-empty English strings")
        assertEquals(en.keys, zh.keys, "Chinese keys mismatch: missing=${en.keys - zh.keys}, extra=${zh.keys - en.keys}")
        assertEquals(en.keys, es.keys, "Spanish keys mismatch: missing=${en.keys - es.keys}, extra=${es.keys - en.keys}")
    }
}
