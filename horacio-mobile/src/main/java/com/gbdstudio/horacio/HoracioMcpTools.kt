package com.gbdstudio.horacio

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Horácio-owned MCP tools: private local memory and, only when configured, Horácio's own search API. */
class HoracioMcpTools(context: Context, private val config: JSONObject) {
    private val memory = HoracioMemoryStore(context.applicationContext)
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()

    internal fun rememberAutomatically(candidate: HoracioMemoryRules.AutomaticFact): Boolean {
        val result = memory.rememberAutomatically(candidate.key, candidate.fact)
        if (result.optBoolean("saved")) indexFact(result.optString("id"), candidate.fact)
        return result.optBoolean("saved")
    }

    fun decorate(request: JSONObject, response: JSONObject): JSONObject {
        if (request.optString("method") != "tools/list") return response
        val tools = response.optJSONObject("result")?.optJSONArray("tools") ?: return response
        val names = (0 until tools.length()).mapNotNull { tools.optJSONObject(it)?.optString("name") }.toSet()
        definitions().forEach { if (it.getString("name") !in names) tools.put(it) }
        return response
    }

    fun handle(request: JSONObject, allowRemember: Boolean, allowForget: Boolean, allowConsoleReview: Boolean = false, callback: (JSONObject) -> Unit): Boolean {
        if (request.optString("method") != "tools/call") return false
        val params = request.optJSONObject("params") ?: return false
        val name = params.optString("name")
        if (name !in TOOL_NAMES) return false
        val id = request.opt("id") ?: return true
        val args = params.optJSONObject("arguments") ?: JSONObject()
        if (name == SEARCH || name == TUTOR) {
            val action = if (name == TUTOR) "O tutor" else "A busca"
            Thread({ callback(runCatching { search(id, args) }.getOrElse { rpc(id, "$action do Horácio não respondeu: ${safeError(it)}", true) }) }, "horacio-search").start()
            return true
        }
        if (name == CENTRAL_KNOWLEDGE || name == CENTRAL_DIARY) {
            Thread({ callback(runCatching { central(id, name, args, allowRemember) }
                .getOrElse { rpc(id, "Central Lilo: ${safeError(it)}", true) }) }, "horacio-central").start()
            return true
        }
        val response = runCatching {
            when (name) {
                REMEMBER -> {
                    require(allowRemember) { "Só posso guardar algo quando a pessoa pedir explicitamente para lembrar." }
                    val fact = args.optString("fact")
                    val saved = memory.remember(fact)
                    indexFact(saved.getString("id"), fact)
                    rpc(id, "Anotado na memória privada do Horácio. Código: ${saved.getString("id")}.", false)
                }
                RECALL -> {
                    val query = args.optString("query")
                    val lexical = memory.recall(query)
                    val semantic = runCatching { semanticRecall(query) }.getOrNull()
                    val found = JSONArray()
                    val seen = HashSet<String>()
                    listOfNotNull(lexical, semantic).forEach { source ->
                        for (i in 0 until source.length()) {
                            val item = source.optJSONObject(i) ?: continue
                            val factId = item.optString("id")
                            if (factId.isNotBlank() && seen.add(factId)) found.put(item)
                            if (found.length() >= 5) break
                        }
                    }
                    val text = if (found.length() == 0) "Não encontrei essa informação na memória privada do Horácio." else
                        (0 until found.length()).joinToString("\n") { i -> val item = found.getJSONObject(i); "[${item.getString("id")}] ${item.getString("text")}" }
                    rpc(id, text, false)
                }
                LIST -> {
                    val found = memory.listRecent()
                    val text = if (found.length() == 0) "A memória do Horácio está vazia." else
                        (0 until found.length()).joinToString("\n") { i -> val item = found.getJSONObject(i); "[${item.getString("id")}] ${item.getString("text")}" }
                    rpc(id, text, false)
                }
                FORGET -> {
                    require(allowForget) { "Só posso apagar uma anotação quando a pessoa pedir explicitamente para esquecer." }
                    val factId = args.optString("id")
                    val removed = memory.forget(factId)
                    if (removed) deleteVectorFact(factId)
                    rpc(id, if (removed) "Anotação removida da memória privada do Horácio." else "Não encontrei esse código na memória do Horácio.", false)
                }
                IMPORT_REVIEWED -> {
                    require(allowConsoleReview) { "Só posso copiar fatos do contexto do console quando a pessoa pedir uma revisão da memória." }
                    val facts = args.optJSONArray("facts") ?: error("Informe a lista de fatos duradouros a copiar.")
                    require(facts.length() in 1..10) { "Copie de 1 a 10 fatos por revisão." }
                    val saved = JSONArray()
                    val seen = HashSet<String>()
                    for (i in 0 until facts.length()) {
                        val fact = HoracioMemoryRules.validateFact(facts.getString(i))
                        val normalized = fact.lowercase().replace(Regex("\\s+"), " ").trim()
                        if (seen.add(normalized)) {
                            val result = memory.rememberReviewed(fact)
                            indexFact(result.getString("id"), fact)
                            if (result.optBoolean("saved")) saved.put(result.getString("id"))
                        }
                    }
                    rpc(id, "Copiei ${saved.length()} fato(s) recebido(s) do contexto atual para a memória privada do Horácio. Não apaguei nem alterei a memória do console XiaoZhi; essa operação não está disponível para este app.", false)
                }
                else -> rpc(id, "Ferramenta Horácio desconhecida.", true)
            }
        }.getOrElse { rpc(id, safeError(it), true) }
        callback(response)
        return true
    }

    private fun memoryGateway(route: String, body: JSONObject): JSONObject? {
        val endpoint = config.optString("horacio_gateway_url").trimEnd('/')
        val token = config.optString("horacio_gateway_token")
        if (endpoint.isBlank() || token.isBlank()) return null
        validateEndpoint(endpoint)
        val requestBody = body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url(endpoint + route).post(requestBody)
            .header("Authorization", "Bearer $token").header("Accept", "application/json")
            .header("User-Agent", "horacio-android/0.2").build()
        return runCatching {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                JSONObject(response.body?.string().orEmpty().take(64 * 1024))
            }
        }.getOrNull()
    }

    /** Index only embeddings and opaque IDs; the original fact stays encrypted on-device. */
    private fun indexFact(id: String, fact: String): Boolean =
        memoryGateway("/api/v1/memory/upsert", JSONObject().put("id", id).put("text", fact))
            ?.optBoolean("saved") == true

    private fun semanticRecall(query: String): JSONArray? {
        val response = memoryGateway("/api/v1/memory/search", JSONObject().put("query", query).put("limit", 5))
            ?: return null
        val results = response.optJSONArray("results") ?: return null
        val ids = JSONArray()
        for (i in 0 until results.length()) {
            val id = results.optJSONObject(i)?.optString("id").orEmpty()
            if (id.matches(Regex("[a-f0-9-]{8,36}", RegexOption.IGNORE_CASE))) ids.put(id)
        }
        return memory.recallByIds(ids)
    }

    private fun deleteVectorFact(id: String) {
        memoryGateway("/api/v1/memory/delete", JSONObject().put("id", id))
    }

    private fun central(id: Any, name: String, args: JSONObject, allowRemember: Boolean): JSONObject {
        return when (name) {
            CENTRAL_KNOWLEDGE -> {
                when (args.optString("action", "search")) {
                    "search" -> {
                        val query = args.optString("query").trim()
                        require(query.length in 2..200) { "Informe um assunto para pesquisar na base compartilhada." }
                        val payload = JSONObject().put("action", "search").put("query", query)
                            .put("limit", args.optInt("limit", 5).coerceIn(1, 10))
                        val category = args.optString("category").takeIf { it in setOf("preference", "memory", "history", "operational") }
                        if (category != null) payload.put("category", category)
                        val data = centralCall("lilo.central.knowledge", payload)
                        val entries = data.optJSONArray("entries") ?: JSONArray()
                        val text = if (entries.length() == 0) "Não encontrei esse assunto na base compartilhada da Central Lilo." else
                            (0 until entries.length()).joinToString("\n\n") { i ->
                                val item = entries.getJSONObject(i)
                                "[${item.optString("id")}] (${item.optString("category")}) ${item.optString("text")}"
                            }
                        rpc(id, "Base compartilhada da Central Lilo — somente fatos comuns aprovados; não inclui diários privados de outros agentes:\n$text", false)
                    }
                    "remember" -> {
                        require(allowRemember) { "Só posso gravar na base compartilhada quando você pedir explicitamente para guardar a informação." }
                        val fact = args.optString("text").trim()
                        require(fact.length in 3..1000) { "Informe um fato duradouro de 3 a 1000 caracteres." }
                        val category = args.optString("category", "memory").ifBlank { "memory" }
                        require(category in setOf("preference", "memory", "history", "operational")) { "Categoria de memória inválida." }
                        val payload = JSONObject().put("action", "remember").put("category", category)
                            .put("text", fact).put("explicit_user_request", true)
                        args.optString("topic").trim().takeIf { it.length >= 3 }?.let { payload.put("topic", it.take(80)) }
                        val data = centralCall("lilo.central.knowledge", payload)
                        rpc(id, "Informação registrada na base compartilhada da Central Lilo. Código: ${data.optString("id")}.", false)
                    }
                    else -> error("Ação inválida para a base compartilhada.")
                }
            }
            CENTRAL_DIARY -> {
                when (args.optString("action", "search")) {
                    "search" -> {
                        val payload = JSONObject().put("profile_id", "horacio")
                            .put("limit", args.optInt("limit", 10).coerceIn(1, 30))
                        args.optString("topic").trim().takeIf { it.isNotBlank() }?.let { payload.put("topic", it.take(100)) }
                        val data = centralCall("lilo.memory.search_episodes", payload)
                        val episodes = data.optJSONArray("episodes") ?: JSONArray()
                        val text = if (episodes.length() == 0) "O diário privado do Horácio ainda não tem registros para esse assunto." else
                            (0 until episodes.length()).joinToString("\n\n") { i ->
                                val item = episodes.getJSONObject(i)
                                "${item.optString("occurred_at")} — ${item.optString("kind")}\nAção: ${item.optString("action")}\nResultado: ${item.optString("result")}\nFonte: ${item.optString("source")}; confiança: ${item.optDouble("confidence", 0.0)}"
                            }
                        rpc(id, "Diário episódico privado do Horácio:\n$text", false)
                    }
                    "record" -> {
                        require(allowRemember) { "Só posso registrar um episódio no diário quando você pedir explicitamente para guardar ou registrar o acontecimento." }
                        val kind = args.optString("kind").trim()
                        val actionText = args.optString("action_text").trim()
                        val resultText = args.optString("result").trim()
                        require(kind.length in 3..60 && actionText.length in 3..500 && resultText.length in 3..500) {
                            "Informe tipo, ação e resultado do episódio."
                        }
                        val source = args.optString("source", "user_report").ifBlank { "user_report" }
                        require(source in setOf("user_report", "tool_observed")) { "O diário aceita somente relatos do usuário ou ações observadas por ferramenta." }
                        val confidence = args.optDouble("confidence", 0.9)
                        require(confidence in 0.7..1.0) { "A confiança do episódio deve estar entre 0,7 e 1,0." }
                        val payload = JSONObject().put("profile_id", "horacio").put("kind", kind).put("actor", "horacio")
                            .put("action", actionText).put("result", resultText).put("source", source)
                            .put("confidence", confidence).put("status", "recorded")
                            .put("idempotency_key", UUID.randomUUID().toString())
                            .put("details", args.optJSONObject("details") ?: JSONObject())
                            .put("evidence", args.optJSONArray("evidence") ?: JSONArray())
                        args.optString("topic").trim().takeIf { it.length >= 3 }?.let { payload.put("topic", it.take(100)) }
                        val data = centralCall("lilo.memory.record_episode", payload)
                        rpc(id, "Episódio salvo no diário privado do Horácio. Código: ${data.optString("id")}.", false)
                    }
                    else -> error("Ação inválida para o diário do Horácio.")
                }
            }
            else -> rpc(id, "Ferramenta central do Horácio desconhecida.", true)
        }
    }

    private fun centralCall(toolName: String, arguments: JSONObject): JSONObject {
        val endpoint = config.optString("central_gateway_url").trimEnd('/')
        val token = config.optString("central_gateway_token")
        require(endpoint.isNotBlank() && token.isNotBlank()) { "A conexão privada com a Central Lilo ainda não foi configurada." }
        validateCentralEndpoint(endpoint)
        val body = JSONObject().put("jsonrpc", "2.0").put("id", System.currentTimeMillis())
            .put("method", "tools/call").put("params", JSONObject().put("name", toolName).put("arguments", arguments))
            .toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url("$endpoint/mcp").post(body)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json, text/event-stream")
            .header("User-Agent", "horacio-android/1.0").build()
        return http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty().take(64 * 1024)
            check(response.isSuccessful) { "Central Lilo respondeu HTTP ${response.code}." }
            val result = JSONObject(raw).optJSONObject("result") ?: error("Resposta MCP inválida da Central Lilo.")
            val envelope = result.optJSONObject("structuredContent") ?: error("A Central Lilo não retornou dados estruturados.")
            if (result.optBoolean("isError") || !envelope.optBoolean("ok")) {
                error(envelope.optJSONObject("error")?.optString("message").orEmpty().ifBlank { "A Central Lilo recusou a operação." })
            }
            envelope.optJSONObject("data") ?: error("A Central Lilo retornou um resultado vazio.")
        }
    }

    private fun validateCentralEndpoint(raw: String) {
        val uri = runCatching { URI(raw) }.getOrNull() ?: error("Endereço da Central inválido.")
        require(uri.scheme == "http" && uri.host?.lowercase()?.endsWith(".ts.net") == true &&
            uri.port == 41840 && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
            uri.rawPath.orEmpty() in listOf("", "/")) {
            "A Central Lilo só pode ser acessada pelo endereço privado Tailscale configurado."
        }
    }

    private fun search(id: Any, args: JSONObject): JSONObject {
        val endpoint = config.optString("horacio_gateway_url").trimEnd('/')
        val token = config.optString("horacio_gateway_token")
        require(endpoint.isNotBlank() && token.isNotBlank()) { "A busca própria do Horácio ainda não foi configurada." }
        validateEndpoint(endpoint)
        val query = args.optString(if (args.has("question")) "question" else "query").trim()
        require(query.length in 3..500) { "Escreva uma busca de 3 a 500 caracteres." }
        val tutor = args.has("question")
        val route = if (tutor) "/api/v1/tutor" else "/api/v1/search"
        val body = JSONObject().put(if (tutor) "question" else "query", query)
            .put("limit", args.optInt("limit", 5).coerceIn(1, 8)).put("specialty", args.optString("specialty", "geral").take(80))
            .toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url(endpoint + route).post(body).header("Authorization", "Bearer $token")
            .header("Accept", "application/json").header("User-Agent", "horacio-android/0.1").build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty().take(64 * 1024)
            check(response.isSuccessful) { "HTTP ${response.code}" }
            val parsed = JSONObject(raw)
            if (tutor) {
                val answer = parsed.optString("answer").take(12000)
                require(answer.isNotBlank()) { "O tutor não retornou uma resposta." }
                val sources = parsed.optJSONArray("sources") ?: JSONArray()
                val refs = (0 until minOf(sources.length(), 8)).joinToString("\n") { i ->
                    val source = sources.getJSONObject(i)
                    "${source.optString("title").take(240)} — ${source.optString("url").take(1500)}"
                }
                return rpc(id, "Tutor Horácio — ${parsed.optString("specialty", "geral")}\n${answer}" + if (refs.isNotBlank()) "\n\nFontes consultadas:\n$refs" else "", false)
            }
            val results = parsed.optJSONArray("results") ?: JSONArray()
            val text = if (results.length() == 0) "A busca não encontrou resultados." else (0 until minOf(results.length(), 8)).joinToString("\n\n") { i ->
                val item = results.getJSONObject(i)
                "${i + 1}. ${item.optString("title").take(300)}\n${item.optString("url").take(1500)}\n${item.optString("snippet").take(1200)}"
            }
            return rpc(id, "Pesquisa independente do Horácio (${parsed.optString("provider", "buscador")}). Confira as fontes:\n$text", false)
        }
    }

    private fun validateEndpoint(raw: String) {
        val uri = runCatching { URI(raw) }.getOrNull() ?: error("Endereço de busca inválido.")
        val host = uri.host?.lowercase().orEmpty()
        require(uri.scheme == "https" && uri.isAbsolute && uri.rawUserInfo == null && uri.port == -1 && uri.rawQuery == null && uri.rawFragment == null &&
            host.endsWith(".workers.dev")) { "Use o endpoint HTTPS próprio do Horácio em workers.dev." }
    }

    private fun definitions() = listOf(
        definition(REMEMBER, "Guarde uma informação curta e duradoura somente quando a pessoa pedir explicitamente para lembrar. Não guarde senhas, tokens, dados financeiros, conteúdo privado de mensagens ou transcrições inteiras.", "fact", 1000),
        JSONObject().put("name", IMPORT_REVIEWED).put("description", "Fluxo de migração solicitado: quando a pessoa pedir para revisar/reciclar a memória do console XiaoZhi, selecione apenas fatos duradouros e úteis que estejam realmente disponíveis no contexto atual do agente e copie-os para a memória privada local com esta ferramenta. Não invente nem afirme que listou toda a memória do console. A ferramenta NÃO apaga nem altera o console. Se não houver fatos do console no contexto, diga isso claramente.")
            .put("inputSchema", JSONObject().put("type", "object").put("additionalProperties", false).put("required", JSONArray().put("facts"))
                .put("properties", JSONObject().put("facts", JSONObject().put("type", "array").put("minItems", 1).put("maxItems", 10)
                    .put("items", JSONObject().put("type", "string").put("minLength", 4).put("maxLength", 1000))))),
        definition(RECALL, "Procure fatos previamente guardados na memória privada local do Horácio. Consulte proativamente quando uma preferência ou projeto anterior for relevante, mesmo sem a pessoa dizer 'lembre'. Se não achar, não invente.", "query", 200),
        JSONObject().put("name", LIST).put("description", "Consulte as anotações recentes da memória privada do Horácio ao retomar um projeto já discutido, para recuperar contexto; também use quando a pessoa pedir para revisar o que está guardado. Não leia fatos pessoais em voz alta sem relevância.")
            .put("inputSchema", JSONObject().put("type", "object").put("additionalProperties", false).put("properties", JSONObject())),
        JSONObject().put("name", FORGET).put("description", "Apague uma anotação apenas quando a pessoa pedir explicitamente para esquecer/remover algo. Use o código que foi devolvido ao guardar ou consultar.")
            .put("inputSchema", JSONObject().put("type", "object").put("additionalProperties", false).put("required", JSONArray().put("id"))
                .put("properties", JSONObject().put("id", JSONObject().put("type", "string").put("minLength", 8).put("maxLength", 36))))
    ).let { list ->
        list.toMutableList().apply {
            if (config.optString("horacio_gateway_url").isNotBlank() && config.optString("horacio_gateway_token").isNotBlank()) {
                add(JSONObject().put("name", SEARCH).put("description", "Pesquise na web usando o mecanismo independente do Horácio. Use quando a resposta depender de informação atual; reporte os links e diferencie fatos das conclusões.")
                    .put("inputSchema", JSONObject().put("type", "object").put("additionalProperties", false).put("required", JSONArray().put("query"))
                        .put("properties", JSONObject().put("query", JSONObject().put("type", "string").put("minLength", 3).put("maxLength", 500))
                            .put("limit", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 8)))))
                add(JSONObject().put("name", TUTOR).put("description", "Consulte o tutor especializado independente do Horácio para orientar uma análise técnica com fontes. Para eletricidade, faça diagnóstico com cuidado, nunca dê instrução para trabalho energizado e deixe clara a necessidade de normas e profissional habilitado.")
                    .put("inputSchema", JSONObject().put("type", "object").put("additionalProperties", false).put("required", JSONArray().put("question"))
                        .put("properties", JSONObject().put("question", JSONObject().put("type", "string").put("minLength", 3).put("maxLength", 500))
                            .put("specialty", JSONObject().put("type", "string").put("enum", JSONArray(listOf("geral", "eletrica", "data_center", "ac_dc", "nr10"))))
                            .put("limit", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 8)))))
            }
            if (centralGatewayConfigured()) {
                add(JSONObject().put("name", CENTRAL_KNOWLEDGE)
                    .put("description", "Consulte somente a base compartilhada da Central Lilo sobre o usuário, projetos, preferências e equipamentos. Não acessa diários privados de outros agentes. Ação remember somente após pedido explícito.")
                    .put("inputSchema", JSONObject().put("type", "object").put("additionalProperties", false).put("required", JSONArray().put("action"))
                        .put("properties", JSONObject()
                            .put("action", JSONObject().put("type", "string").put("enum", JSONArray(listOf("search", "remember"))))
                            .put("query", JSONObject().put("type", "string").put("minLength", 2).put("maxLength", 200))
                            .put("limit", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 10))
                            .put("category", JSONObject().put("type", "string").put("enum", JSONArray(listOf("preference", "memory", "history", "operational"))))
                            .put("text", JSONObject().put("type", "string").put("minLength", 3).put("maxLength", 1000))
                            .put("topic", JSONObject().put("type", "string").put("minLength", 3).put("maxLength", 80)))))
                add(JSONObject().put("name", CENTRAL_DIARY)
                    .put("description", "Pesquise ou registre episódios importantes no diário privado do Horácio, perfil horacio. Não consulta nem altera os diários privados do Preguinho ou Beat. Grave apenas relatos do usuário ou ações realmente observadas.")
                    .put("inputSchema", JSONObject().put("type", "object").put("additionalProperties", false).put("required", JSONArray().put("action"))
                        .put("properties", JSONObject()
                            .put("action", JSONObject().put("type", "string").put("enum", JSONArray(listOf("search", "record"))))
                            .put("topic", JSONObject().put("type", "string").put("minLength", 3).put("maxLength", 100))
                            .put("limit", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 30))
                            .put("kind", JSONObject().put("type", "string").put("minLength", 3).put("maxLength", 60))
                            .put("action_text", JSONObject().put("type", "string").put("minLength", 3).put("maxLength", 500))
                            .put("result", JSONObject().put("type", "string").put("minLength", 3).put("maxLength", 500))
                            .put("source", JSONObject().put("type", "string").put("enum", JSONArray(listOf("user_report", "tool_observed"))))
                            .put("confidence", JSONObject().put("type", "number").put("minimum", 0.7).put("maximum", 1.0))
                            .put("details", JSONObject().put("type", "object"))
                            .put("evidence", JSONObject().put("type", "array").put("maxItems", 8).put("items", JSONObject().put("type", "string").put("maxLength", 500))))))
            }
        }
    }

    private fun centralGatewayConfigured(): Boolean =
        config.optString("central_gateway_url").isNotBlank() && config.optString("central_gateway_token").isNotBlank()

    private fun definition(name: String, description: String, field: String, max: Int) = JSONObject().put("name", name).put("description", description)
        .put("inputSchema", JSONObject().put("type", "object").put("additionalProperties", false).put("required", JSONArray().put(field))
            .put("properties", JSONObject().put(field, JSONObject().put("type", "string").put("minLength", if (field == "query") 2 else 4).put("maxLength", max))))

    private fun safeError(error: Throwable) = (error.message ?: "Não consegui concluir a operação.").take(220)
    private fun rpc(id: Any, text: String, error: Boolean) = JSONObject().put("jsonrpc", "2.0").put("id", id)
        .put("result", JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text))).put("isError", error))

    companion object {
        const val REMEMBER = "horacio.memory.remember"
        const val RECALL = "horacio.memory.recall"
        const val LIST = "horacio.memory.list"
        const val FORGET = "horacio.memory.forget"
        const val IMPORT_REVIEWED = "horacio.memory.import_console_reviewed"
        const val SEARCH = "horacio.web.search"
        const val TUTOR = "horacio.specialist.tutor"
        const val CENTRAL_KNOWLEDGE = "horacio.central.knowledge"
        const val CENTRAL_DIARY = "horacio.central.diary"
        private val TOOL_NAMES = setOf(REMEMBER, RECALL, LIST, FORGET, IMPORT_REVIEWED, SEARCH, TUTOR, CENTRAL_KNOWLEDGE, CENTRAL_DIARY)
    }
}
