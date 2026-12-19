package com.opencodego.chat.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModelCatalogFallbackTest {

    private val models: List<ModelInfo> by lazy {
        val file = listOf(
            File("src/main/res/raw/fallback_models.json"),
            File("app/src/main/res/raw/fallback_models.json")
        ).firstOrNull { it.exists() } ?: error("fallback_models.json not found")
        AppJson.decodeFromString<List<ModelInfo>>(file.readText(Charsets.UTF_8))
    }

    @Test
    fun bundledCatalogParsesAndCoversAllProtocols() {
        assertTrue(models.size >= 25)
        assertEquals(models.size, models.map { it.id }.distinct().size)
        val protocols = models.map { it.protocol }.toSet()
        assertEquals(ApiProtocol.entries.toSet(), protocols)
        assertTrue(models.any { it.id == ModelCatalogKeys.DEFAULT_MODEL_ID })
        assertTrue(models.any { it.featured })
        assertTrue(models.any { it.supportsImages })
        assertTrue(models.any { it.supportsPdf })
        assertTrue(models.any { it.free })
        assertTrue(models.all { it.name.isNotBlank() })
        assertTrue(models.all { it.baseUrl.startsWith("https://opencode.ai/inference/go/") })
    }

    @Test
    fun featuredDefaultModelIsFullyPopulated() {
        val deepseek = models.first { it.id == ModelCatalogKeys.DEFAULT_MODEL_ID }
        assertEquals("DeepSeek V4.1 Flash 1214", deepseek.name)
        assertEquals(ApiProtocol.CHAT_COMPLETIONS, deepseek.protocol)
        assertTrue(deepseek.featured)
        assertTrue(deepseek.supportsImages)
        assertTrue(deepseek.supportsReasoning)
        assertFalse(deepseek.supportsPdf)
        assertEquals(1_000_000, deepseek.contextWindow)
        assertEquals("1M context", deepseek.contextLabel)
        assertEquals(100.0, deepseek.goMonthlyLimit!!, 0.001)
        assertEquals("$100 Go usage / mo", deepseek.goLimitLabel)
    }

    @Test
    fun nativePdfModelsUsePdfCapableProtocols() {
        val pdfModels = models.filter { it.supportsPdf }
        assertTrue(pdfModels.isNotEmpty())
        assertTrue(pdfModels.any { it.protocol == ApiProtocol.RESPONSES })
        assertTrue(pdfModels.any { it.protocol == ApiProtocol.MESSAGES })
        assertTrue(pdfModels.any { it.protocol == ApiProtocol.INTERACTIONS })
    }

    @Test
    fun contextAndLimitLabelsAreReadable() {
        assertEquals("1M context", ModelInfo("a", "A", contextWindow = 1_000_000).contextLabel)
        assertEquals("128K context", ModelInfo("a", "A", contextWindow = 128_000).contextLabel)
        assertEquals("", ModelInfo("a", "A").contextLabel)
        assertEquals("Free", ModelInfo("a", "A", free = true).goLimitLabel)
        assertEquals("$15 Go usage / mo", ModelInfo("a", "A", goMonthlyLimit = 15.0).goLimitLabel)
        assertEquals("$2.50 Go usage / mo", ModelInfo("a", "A", goMonthlyLimit = 2.5).goLimitLabel)
        assertEquals(null, ModelInfo("a", "A").goLimitLabel)
    }
}
