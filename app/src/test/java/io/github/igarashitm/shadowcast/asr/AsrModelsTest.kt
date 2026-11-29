package io.github.igarashitm.shadowcast.asr

import io.github.igarashitm.shadowcast.asr.AsrModel.Family
import io.github.igarashitm.shadowcast.asr.AsrModel.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrModelsTest {
    private val required = mapOf(
        Family.WHISPER to setOf(Role.ENCODER, Role.DECODER, Role.TOKENS),
        Family.MOONSHINE to
            setOf(Role.PREPROCESSOR, Role.ENCODER, Role.UNCACHED_DECODER, Role.CACHED_DECODER, Role.TOKENS),
        Family.TRANSDUCER to setOf(Role.ENCODER, Role.DECODER, Role.JOINER, Role.TOKENS),
        Family.NEMO_TRANSDUCER to setOf(Role.ENCODER, Role.DECODER, Role.JOINER, Role.TOKENS),
        Family.SENSE_VOICE to setOf(Role.MODEL, Role.TOKENS),
        Family.NEMO_CTC to setOf(Role.MODEL, Role.TOKENS),
    )

    @Test
    fun everyModelHasTheFilesItsFamilyNeeds() {
        assertEquals(AsrModels.ALL.size, AsrModels.ALL.map { it.id }.toSet().size)
        for (model in AsrModels.ALL) {
            assertEquals(model.id, required.getValue(model.family), model.files.map { it.role }.toSet())
            assertTrue(model.id, Regex("[0-9a-f]{40}").matches(model.revision))
            for (file in model.files) {
                assertTrue(file.name, file.bytes > 0)
                file.sha256?.let { assertTrue(file.name, Regex("[0-9a-f]{64}").matches(it)) }
                if (file.role != Role.TOKENS) assertTrue("${model.id} ${file.name} has no SHA-256", file.sha256 != null)
            }
        }
    }

    @Test
    fun noModelUnderANonCommercialLicence() {
        val allowed = setOf("Apache-2.0", "MIT", "CC-BY-4.0 (NVIDIA)", "FunASR Model License 1.1")
        assertTrue(AsrModels.ALL.all { it.licence in allowed })
    }

    @Test
    fun urlsPointAtThePinnedRevision() {
        val model = AsrModels.of("whisper-tiny-en")!!
        assertEquals(
            "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny.en/resolve/" +
                "d026532c022fa99fd789d6b32446a1df7b6bfc43/tiny.en-encoder.int8.onnx",
            model.url(model.file(Role.ENCODER)),
        )
        assertEquals("103 MB, MIT", model.summary)
        assertNull(AsrModels.of("nope"))
    }

    @Test
    fun japaneseModelsAreMarkedAndOnlyThem() {
        val japanese = AsrModels.ALL.filter { it.supports("ja") }.map { it.id }
        assertEquals(listOf("sense-voice-2025-09-09", "reazonspeech-k2-v2-ja", "parakeet-tdt-ctc-0.6b-ja"), japanese)
        assertTrue(AsrModels.PARAKEET.none { it.supports("ja") })
        assertTrue(AsrModels.of("reazonspeech-k2-v2-ja")!!.supports("ja"))
    }

    @Test
    fun theEngineOffersBothParakeetModelsLargerFirst() {
        assertEquals(listOf("parakeet-tdt-0.6b-v2", "parakeet-tdt-110m"), AsrModels.PARAKEET.map { it.id })
        assertTrue(AsrModels.PARAKEET_LARGE.bytes > AsrModels.PARAKEET_SMALL.bytes)
        assertTrue(AsrModels.PARAKEET.all { it.family == Family.NEMO_TRANSDUCER })
    }
}
