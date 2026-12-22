package com.gbdstudio.horacio

import java.text.Normalizer

/** Pure rules for the Horácio-only memory store. */
internal object HoracioMemoryRules {
    data class AutomaticFact(val key: String, val fact: String)

    private val sensitive = Regex("(?i)\\b(senha|password|passcode|api[ -]?key|token|cvv|cpf|cnpj|código de recuperação|codigo de recuperacao|chave privada|cartão de crédito|cartao de credito|conta bancária|conta bancaria|dados bancários|dados bancarios|chave pix)\\b")
    private val tokenPattern = Regex("[\\p{L}\\p{N}]{2,}")
    private val rememberIntent = Regex("\\b(lembre|lembra|guarde|guarda|anote|anota|registre|registra|memorize|memoriza|salve|salva)\\b.*\\b(que|isso|isto|memoria|de|depois|para|pra|projeto|preferencia|proxima|proximo|gosto|ai)\\b|\\b(guarde|guarda|anote|anota)\\b.*\\b(memoria)\\b")
    private val forgetIntent = Regex("\\b(esqueca|esquece|apague|apaga|remova|remove|delete)\\b.*\\b(memoria|anotacao|anotacoes|isso)\\b")

    fun validateFact(value: String): String {
        val clean = value.trim().replace(Regex("\\s+"), " ")
        require(clean.length in 4..1000) { "MEMORY_TEXT_LENGTH" }
        require(!sensitive.containsMatchIn(clean)) { "MEMORY_SENSITIVE_CONTENT" }
        return clean
    }

    fun score(query: String, fact: String): Int {
        val q = tokens(query)
        if (q.isEmpty()) return 0
        val f = tokens(fact).toSet()
        return q.count { it in f }
    }

    fun queryTokenCount(query: String): Int = tokens(query).size

    fun explicitlyRequestsRemember(value: String): Boolean = normalize(value).let(rememberIntent::containsMatchIn)
    fun explicitlyRequestsForget(value: String): Boolean = normalize(value).let(forgetIntent::containsMatchIn)

    /** Explicitly asks Horácio to review console-context facts and copy the useful ones locally. */
    fun explicitlyRequestsConsoleMemoryReview(value: String): Boolean {
        val n = normalize(value)
        val console = Regex("\\b(console|xiaozhi|xiaozhi)\\b").containsMatchIn(n)
        val memory = Regex("\\b(memoria|memorias|lembrancas)\\b").containsMatchIn(n)
        val action = Regex("\\b(revise|revisar|revisa|recicle|reciclar|recicla|transfira|transferir|copie|copiar|passe|passar|salve|salvar|guarde|guardar|capte|captar|capta|jogue|jogar|joga|migre|migrar|selecione|selecionar)\\b").containsMatchIn(n)
        val destination = Regex("\\b(privada|horacio|horacio)\\b").containsMatchIn(n)
        return console && memory && action && destination
    }

    /** Conservative local curation: retain only clearly durable first-person preferences and project facts. */
    fun automaticCandidate(value: String): AutomaticFact? {
        val clean = value.trim().replace(Regex("\\s+"), " ")
        if (clean.length !in 20..240 || clean.contains('?') || explicitlyRequestsRemember(clean) || explicitlyRequestsForget(clean)) return null
        val n = normalize(clean)
        if (sensitive.containsMatchIn(clean) || temporary.containsMatchIn(n)) return null

        val avatar = Regex("\\bmeu avatar e (.{3,160})$").find(n)
        if (avatar != null) return candidate("profile.avatar", clean)

        val preference = Regex("\\b(?:eu )?prefiro (.{5,180})$").find(n)
        if (preference != null) {
            val topic = when {
                "voz" in preference.groupValues[1] -> "voice"
                "resposta" in preference.groupValues[1] -> "response"
                "interface" in preference.groupValues[1] -> "interface"
                else -> "general"
            }
            return candidate("preference.$topic", clean)
        }

        val ongoing = Regex("\\b(?:estou|estamos) (?:desenvolvendo|trabalhando|construindo) (.{5,180})$").find(n)
        if (ongoing != null) {
            val topic = slug(Regex("\\b(?:para|porque|pois|que)\\b").split(ongoing.groupValues[1]).first())
            if (topic.length >= 3) return candidate("project.$topic", clean)
        }

        val project = Regex("\\b(?:o )?projeto ([\\p{L}\\p{N}][\\p{L}\\p{N}_-]{1,28})\\b").find(n)
        if (project != null && Regex("\\b(?:usa|utiliza|serve|e para|tem como objetivo|esta sendo desenvolvido)\\b").containsMatchIn(n)) {
            return candidate("project.${slug(project.groupValues[1])}", clean)
        }
        return null
    }

    private fun candidate(key: String, fact: String): AutomaticFact? = runCatching {
        AutomaticFact(key, validateFact(fact))
    }.getOrNull()

    private fun slug(value: String): String = normalize(value).replace(Regex("[^a-z0-9]+"), ".").trim('.').take(40)

    private fun tokens(value: String): List<String> = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").let { tokenPattern.findAll(it).map { m -> m.value }.distinct().toList() }

    private fun normalize(value: String): String = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    private val temporary = Regex("\\b(hoje|agora|ontem|amanha|essa semana|por enquanto|temporario|temporaria|so por hoje)\\b")
}
