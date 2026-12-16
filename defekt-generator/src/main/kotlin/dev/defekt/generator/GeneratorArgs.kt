package dev.defekt.generator

import java.io.OutputStream
import java.io.PrintStream
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.exists

/**
 * Parsed command-line arguments for [Generator].
 */
data class GeneratorArgs(
    val inputPaths: List<Path>,
    val documentationPath: Path? = null,
    val configPath: Path? = null,
    val configFileName: String = DEFAULT_CONFIG_FILE_NAME,
    val debug: Boolean = false,
) {

    /**
     * Constructs a [Generator] configured with these arguments.
     */
    fun toGenerator(): Generator = Generator(
        inputPaths = inputPaths,
        documentationPath = documentationPath,
        configPath = configPath,
        outPrinter = if (debug) System.out else NullPrintStream,
        configFileName = configFileName,
    )

    companion object {
        const val DEFAULT_CONFIG_FILE_NAME: String = "config"

        /**
         * Parses CLI [args] supporting `--input`/`-i`, `--documentation`/`-d`, `--config`/`-c`,
         * `--config-name`, and `--debug`.
         */
        fun parse(args: Array<String>): GeneratorArgs {
            val inputs = mutableListOf<Path>()
            var documentationPath: Path? = null
            var configPath: Path? = null
            var configFileName = DEFAULT_CONFIG_FILE_NAME
            var debug = false

            var index = 0
            while (index < args.size) {
                when (val arg = args[index]) {
                    "-i", "--input" -> {
                        val value = requireValue(args, ++index, arg)
                        value.split(',', ';')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .forEach { rawPath ->
                                val path = Path(rawPath)
                                require(path.exists()) { "Input path does not exist: $path" }
                                inputs.add(path)
                            }
                    }

                    "-d", "--documentation" -> {
                        documentationPath = Path(requireValue(args, ++index, arg))
                    }

                    "-c", "--config" -> {
                        configPath = Path(requireValue(args, ++index, arg))
                    }

                    "--config-name" -> {
                        configFileName = requireValue(args, ++index, arg)
                    }

                    "--debug" -> {
                        debug = true
                    }

                    else -> throw IllegalArgumentException("Unknown argument: $arg")
                }
                index++
            }

            require(inputs.isNotEmpty()) { "Missing required option --input (-i)." }

            return GeneratorArgs(
                inputPaths = inputs,
                documentationPath = documentationPath,
                configPath = configPath,
                configFileName = configFileName,
                debug = debug,
            )
        }

        private fun requireValue(args: Array<String>, index: Int, flag: String): String {
            require(index < args.size) { "Missing value for option $flag." }
            return args[index]
        }
    }
}

private object NullPrintStream : PrintStream(
    object : OutputStream() {
        override fun write(b: Int) {
            // discard output when debug mode is disabled
        }
    }
)
