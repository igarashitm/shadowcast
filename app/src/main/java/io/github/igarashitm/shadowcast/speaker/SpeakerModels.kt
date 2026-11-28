package io.github.igarashitm.shadowcast.speaker

/** A speaker embedding model in sherpa-onnx's ONNX format. */
data class SpeakerModel(
    val id: String,
    val name: String,
    val url: String,
    val sha256: String,
    val bytes: Long,
    /** Shown in Settings with the download, as the licence asks. */
    val attribution: String,
)

/**
 * The model Shadowcast downloads itself. Only freely redistributable models belong here; a model
 * under a personal-use licence is picked by the user from a file they downloaded (see
 * `SpeakerModelStore.import`), so Shadowcast never fetches or passes it on.
 */
object SpeakerModels {
    val DEFAULT = SpeakerModel(
        id = "wespeaker-resnet34-lm",
        name = "WeSpeaker ResNet34-LM (English)",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/" +
            "wespeaker_en_voxceleb_resnet34_LM.onnx",
        sha256 = "e9848563da86f263117134dfd7ad63c92355b37de492b55e325400c9d9c39012",
        bytes = 26_530_550,
        attribution = "WeSpeaker ResNet34-LM, trained on VoxCeleb (CC BY 4.0), converted by sherpa-onnx (Apache-2.0).",
    )

    /** File name of a model the user picked, inside the app's model folder. */
    const val CUSTOM_FILE = "custom.onnx"
}
