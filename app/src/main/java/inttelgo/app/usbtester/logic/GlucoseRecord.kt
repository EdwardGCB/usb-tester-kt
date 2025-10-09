package inttelgo.app.usbtester.logic

data class GlucoseRecord(
    val index: Int,
    val value: Int,
    val timestamp: String,
    val isControl: Boolean
)