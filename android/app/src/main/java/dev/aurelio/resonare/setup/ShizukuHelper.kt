package dev.aurelio.resonare.setup

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/**
 * Shizuku (https://github.com/RikkaApps/Shizuku) é um app de código aberto que
 * roda um pequeno serviço com as mesmas permissões do ADB. Ele liga pela
 * Depuração sem fio do próprio celular, sem computador e sem root.
 *
 * O Resonare usa o Shizuku só para rodar os mesmos dois comandos da
 * configuração por ADB ([COMMANDS]) e nada mais.
 */
object ShizukuHelper {

    const val PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE = 4210
    private const val TAG = "Resonare"

    enum class State {
        /** App do Shizuku não está instalado. */
        NOT_INSTALLED,
        /** Instalado, mas o serviço não está rodando (precisa tocar em Iniciar no Shizuku). */
        NOT_RUNNING,
        /** Versão antiga do Shizuku (antes da 11): pedir para atualizar. */
        OUTDATED,
        /** Rodando, falta o usuário autorizar o Resonare no Shizuku. */
        NEEDS_PERMISSION,
        /** Pronto para liberar. */
        READY,
    }

    private val _state = MutableStateFlow(State.NOT_INSTALLED)
    val state: StateFlow<State> = _state

    private var appContext: Context? = null

    /** Chamar uma vez (Application.onCreate). */
    fun init(context: Context) {
        appContext = context.applicationContext
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener { refresh() }
        Shizuku.addRequestPermissionResultListener { _, _ -> refresh() }
        refresh()
    }

    fun refresh() {
        val ctx = appContext ?: return
        _state.value = runCatching { compute(ctx) }.getOrDefault(State.NOT_RUNNING)
    }

    private fun compute(ctx: Context): State {
        val installed = runCatching { ctx.packageManager.getPackageInfo(PACKAGE, 0) }.isSuccess
        if (!Shizuku.pingBinder()) return if (installed) State.NOT_RUNNING else State.NOT_INSTALLED
        if (Shizuku.isPreV11()) return State.OUTDATED
        return if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) State.READY
        else State.NEEDS_PERMISSION
    }

    /** Mostra a janela do Shizuku perguntando se o Resonare pode usá-lo. */
    fun requestPermission() {
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }.onFailure { Log.w(TAG, "Shizuku", it) }
    }

    fun commands(packageName: String) = listOf(
        listOf("pm", "grant", packageName, "android.permission.DUMP"),
        listOf("appops", "set", packageName, "PROJECT_MEDIA", "allow"),
    )

    /**
     * Roda os dois comandos pelo Shizuku. Devolve null se deu certo ou a
     * mensagem de erro.
     */
    suspend fun grantAll(packageName: String): String? = runCommands(commands(packageName))

    /** Comando para o acesso de uso (opcional, troca automática dos perfis por conteúdo). */
    fun usageAccessCommand(packageName: String) = listOf("appops", "set", packageName, "GET_USAGE_STATS", "allow")

    /** Roda os comandos pelo Shizuku. Devolve null se deu certo ou a mensagem de erro. */
    suspend fun runCommands(cmds: List<List<String>>): String? = withContext(Dispatchers.IO) {
        try {
            for (cmd in cmds) {
                val p = newProcess(cmd.toTypedArray())
                val err = p.errorStream.bufferedReader().readText().trim()
                val code = p.waitFor()
                if (code != 0) return@withContext "\"${cmd.joinToString(" ")}\" falhou ($code): $err"
            }
            null
        } catch (e: Exception) {
            Log.w(TAG, "Falha ao liberar pelo Shizuku", e)
            e.message ?: e.javaClass.simpleName
        }
    }

    // A API 13 do Shizuku deixou newProcess privado (recomenda um "user
    // service"), mas ele continua lá e é o jeito mais simples e transparente
    // de rodar dois comandos de shell. Mesmo efeito do ADB.
    private fun newProcess(cmd: Array<String>): Process {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
        )
        m.isAccessible = true
        return m.invoke(null, cmd, null, null) as Process
    }
}
