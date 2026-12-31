package io.github.igarashitm.shadowcast.asr

import io.github.igarashitm.shadowcast.asr.AsrModel.Family
import io.github.igarashitm.shadowcast.asr.AsrModel.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrModelsTest {
    private val required = mapOf(
        Family.TRANSDUCER to setOf(Role.ENCODER, Role.DECODER, Role.JOINER, Role.TOKENS),
        Family.NEMO_TRANSDUCER to setOf(Role.ENCODER, Role.DECODER, Role.JOINER, Role.TOKENS),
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
        val allowed = setOf("Apache-2.0", "CC-BY-4.0 (NVIDIA)")
        assertTrue(AsrModels.ALL.all { it.licence in allowed })
    }

    @Test
    fun urlsPointAtThePinnedRevision() {
        val model = AsrModels.of("parakeet-tdt-0.6b-v2")!!
        assertEquals(
            "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/" +
                "84b478d541cdbf0c296a7ab5f1e20a6f8f998114/encoder.int8.onnx",
            model.url(model.file(Role.ENCODER)),
        )
        assertEquals("661 MB, CC-BY-4.0 (NVIDIA)", model.summary)
        assertNull(AsrModels.of("nope"))
    }

    @Test
    fun japaneseModelsAreMarkedAndOnlyThem() {
        val japanese = AsrModels.ALL.filter { it.supports("ja") }.map { it.id }
        assertEquals(listOf("reazonspeech-k2-v2-ja", "parakeet-tdt-ctc-0.6b-ja"), japanese)
        assertTrue(AsrModels.PARAKEET.none { it.supports("ja") })
        assertTrue(AsrModels.of("reazonspeech-k2-v2-ja")!!.supports("ja"))
    }

    @Test
    fun theBenchmarkComparesOnlyWhatIsStillOpen() {
        assertEquals(
            listOf("parakeet-tdt-0.6b-v2", "parakeet-tdt-110m", "reazonspeech-k2-v2-ja", "parakeet-tdt-ctc-0.6b-ja"),
            AsrModels.ALL.map { it.id },
        )
    }

    @Test
    fun theEngineOffersBothParakeetModelsLargerFirst() {
        assertEquals(listOf("parakeet-tdt-0.6b-v2", "parakeet-tdt-110m"), AsrModels.PARAKEET.map { it.id })
        assertTrue(AsrModels.PARAKEET_LARGE.bytes > AsrModels.PARAKEET_SMALL.bytes)
        assertTrue(AsrModels.PARAKEET.all { it.family == Family.NEMO_TRANSDUCER })
    }
}
