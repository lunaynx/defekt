object Versions {

    const val DEFEKT: String = "0.1.0-alpha.1"
    const val SNAPSHOT_NAME: String = "main"

    fun currentOrSnapshot(): String {
        if (System.getProperty("snapshot")?.toBoolean() == true) {
            return "$SNAPSHOT_NAME-SNAPSHOT"
        }
        return DEFEKT
    }
}
