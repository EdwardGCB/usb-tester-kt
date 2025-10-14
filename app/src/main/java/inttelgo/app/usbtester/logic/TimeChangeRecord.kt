package inttelgo.app.usbtester.logic

data class TimeChangeRecord(
    val index: Int,
    val fromTimestamp: String,
    val toTimestamp: String,
    val valid: Boolean
)
