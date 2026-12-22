package com.gbdstudio.horacio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HoracioMemoryRulesTest {
    @Test fun normalizesAndBoundsFacts() {
        assertEquals("Projeto Horácio usa memória local", HoracioMemoryRules.validateFact("  Projeto   Horácio usa memória local  "))
        assertThrows(IllegalArgumentException::class.java) { HoracioMemoryRules.validateFact("oi") }
        assertThrows(IllegalArgumentException::class.java) { HoracioMemoryRules.validateFact("Minha senha é teste123") }
        assertThrows(IllegalArgumentException::class.java) { HoracioMemoryRules.validateFact("Token da API: ABCD") }
        assertThrows(IllegalArgumentException::class.java) { HoracioMemoryRules.validateFact("Dados bancários da conta principal") }
    }

    @Test fun ranksMatchingFactsByQueryWordOverlap() {
        assertEquals(2, HoracioMemoryRules.score("voz do Horacio", "Horácio prefere voz natural"))
        assertEquals(0, HoracioMemoryRules.score("tablet azul", "Horácio prefere voz natural"))
    }

    @Test fun memoryWriteAndDeletionRequireClearPortugueseIntent() {
        assertEquals(true, HoracioMemoryRules.explicitlyRequestsRemember("Lembre que minha voz preferida é natural"))
        assertEquals(true, HoracioMemoryRules.explicitlyRequestsRemember("Guarde na memória que o Horácio usa a tartaruga"))
        assertEquals(false, HoracioMemoryRules.explicitlyRequestsRemember("Minha voz preferida é natural"))
        assertEquals(true, HoracioMemoryRules.explicitlyRequestsForget("Apague isso da memória"))
        assertEquals(false, HoracioMemoryRules.explicitlyRequestsForget("O que você lembra da memória?"))
    }

    @Test fun consoleMemoryImportRequiresAnExplicitReviewRequest() {
        assertEquals(true, HoracioMemoryRules.explicitlyRequestsConsoleMemoryReview("Revise a memória do console e passe o que for importante para a memória privada do Horácio"))
        assertEquals(true, HoracioMemoryRules.explicitlyRequestsConsoleMemoryReview("Recicle as memórias XiaoZhi para a memória privada"))
        assertEquals(true, HoracioMemoryRules.explicitlyRequestsConsoleMemoryReview("Capta o que for importante da memória do console e joga na memória privada"))
        assertEquals(false, HoracioMemoryRules.explicitlyRequestsConsoleMemoryReview("Qual é meu avatar?"))
        assertEquals(false, HoracioMemoryRules.explicitlyRequestsConsoleMemoryReview("Revise a memória privada do Horácio"))
    }

    @Test fun automaticallyCuratesOnlyClearDurableUserStatements() {
        assertEquals("profile.avatar", HoracioMemoryRules.automaticCandidate("Meu avatar é a tartaruga")?.key)
        assertEquals("preference.voice", HoracioMemoryRules.automaticCandidate("Eu prefiro uma voz mais grave para o Horácio")?.key)
        assertEquals("project.horacio", HoracioMemoryRules.automaticCandidate("O projeto Horácio usa uma memória privada local")?.key)
        assertEquals(null, HoracioMemoryRules.automaticCandidate("Que horas são?"))
        assertEquals(null, HoracioMemoryRules.automaticCandidate("Hoje prefiro uma voz mais grave para o Horácio"))
        assertEquals(null, HoracioMemoryRules.automaticCandidate("Lembre que meu avatar é a tartaruga"))
        assertEquals(null, HoracioMemoryRules.automaticCandidate("Meu token da API é abcdef123456"))
    }
}
