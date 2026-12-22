# Horácio — Android Voice Companion

Aplicativo Android independente que conecta um avatar de mesa chamado Horácio ao serviço XiaoZhi. O projeto reúne interface em Kotlin, conversa por voz, avatar animado, ferramentas MCP e memória local protegida.

> **Status: laboratório de portfólio / versão experimental.** Este repositório contém uma cópia sanitizada do projeto. Endereços privados, identificadores do aparelho, credenciais, arquivos de backup e mídia bruta de origem não fazem parte da publicação.

## O que o projeto faz

- **Cliente Android para XiaoZhi:** realiza o vínculo pelo fluxo OTA, abre uma sessão de voz via WebSocket seguro e trata mensagens, áudio e eventos da conversa.
- **Avatar próprio:** exibe um vídeo de espera sem áudio, sprites para boca fechada/fala/abertura ampla e uma camada de piscada. A boca acompanha o nível do áudio efetivamente reproduzido, com suavização.
- **Conversa e transcrição:** alterna entre a visualização do avatar e a interface de conversa escrita, respeitando os recursos aceitos pelo servidor.
- **Foto sob ação do usuário:** permite anexar manualmente uma imagem. O app só chama a ferramenta de visão quando o servidor anuncia essa capacidade na sessão ativa. Não há captura contínua da câmera.
- **Memória privada local:** permite guardar, consultar, listar e apagar fatos. O conteúdo é cifrado no aparelho com AES-GCM e uma chave mantida pelo Android Keystore.
- **Ferramentas MCP:** registra ferramentas de memória e, quando configurado, ferramentas independentes de pesquisa e tutor técnico.
- **Gateway opcional:** há um Worker Cloudflare separado para pesquisa, tutor especializado e indexação semântica por vetores. O tutor começa desativado no arquivo de exemplo.

## Arquitetura em uma visão

    Usuário
      |
      v
    Horácio Android (Kotlin + Jetpack Compose)
      |-- Avatar: vídeo ocioso + sprites + sincronização de boca
      |-- XiaoZhiVoiceClient
      |      |-- HTTP/OTA: cadastro e dados de sessão
      |      |-- WebSocket seguro: voz, texto, eventos e MCP
      |-- HoracioMcpTools
      |      |-- HoracioMemoryStore
      |      |     |-- AES-GCM
      |      |     |-- Android Keystore
      |      |-- Gateway opcional (HTTPS + token)
      |             |-- Pesquisa web
      |             |-- Tutor técnico (Workers AI)
      |             |-- Embeddings BGE-M3 + Vectorize
      |
      +-- Visão: foto escolhida pelo usuário, apenas quando a sessão anuncia a ferramenta

A Central Lilo é uma integração privada opcional. Ela não é necessária para iniciar o aplicativo e não está hospedada neste repositório. O endereço e a credencial devem ser próprios de quem configurar essa integração.

## Tecnologias

| Área | Tecnologia |
|---|---|
| Aplicativo | Android, Kotlin, Jetpack Compose |
| Rede de voz | OkHttp WebSocket sobre TLS |
| Cadastro | HTTP OTA do XiaoZhi |
| Mensagens e ferramentas | JSON-RPC 2.0 e Model Context Protocol (MCP) |
| Áudio | Opus na sessão de voz; reprodução e análise do áudio recebido |
| Avatar | Android VideoView, imagens PNG e animações GIF |
| Memória local | Android Keystore, AES/GCM/NoPadding e armazenamento privado do app |
| Gateway opcional | Cloudflare Workers, Workers AI e Vectorize |
| Pesquisa | Mwmbl como provedor inicial; Tavily e SearXNG opcionais |
| Testes | JUnit no Android e Node.js test runner no Worker |

## Estrutura do repositório

    horacio-mobile-assistant/
    ├── horacio-mobile/                 # aplicativo Android
    │   └── src/
    │       ├── main/                   # Kotlin, manifest e recursos do avatar
    │       └── test/                   # testes unitários
    ├── cloudflare/
    │   └── horacio-gateway/            # Worker opcional
    │       ├── src/
    │       └── test/
    ├── docs/
    │   ├── ARQUITETURA.md
    │   ├── CONFIGURACAO-XIAOZHI.md
    │   ├── SEGURANCA-E-PRIVACIDADE.md
    │   ├── TERMOS-TECNICOS.md
    │   └── GUIA-DE-ESTUDO-ENTREVISTA.md
    └── README.md

## Compilar o aplicativo Android

### Requisitos

- Android Studio compatível com o Android Gradle Plugin usado neste projeto.
- JDK 21 para o Gradle Daemon configurado pelo projeto.
- Android SDK 36, incluindo o nível secundário indicado no arquivo Gradle.
- Windows, Linux ou macOS. Os comandos abaixo usam Windows PowerShell.

Abra a pasta raiz do projeto no Android Studio e aguarde a sincronização do Gradle. O SDK local deve ser configurado pelo Android Studio; o arquivo local.properties não é versionado.

### Testes e APK de depuração

Na raiz do projeto:

    .\gradlew.bat :horacio-mobile:testDebugUnitTest :horacio-mobile:assembleDebug --console=plain

O APK de depuração é gerado em:

    horacio-mobile/build/outputs/apk/debug/horacio-mobile-debug.apk

O APK não é publicado neste repositório. A versão debug serve para desenvolvimento e testes, não é uma distribuição assinada para produção.

## Vincular o aplicativo ao agente XiaoZhi

1. Instale e abra o aplicativo em um Android.
2. Abra os controles do Horácio e toque em **Atualizar vínculo**.
3. O aplicativo solicita o cadastro ao serviço OTA do XiaoZhi. Se o servidor exigir ativação, o app mostra o código de ativação retornado.
4. Entre no Console XiaoZhi, abra o agente desejado e use a opção de adicionar/vincular dispositivo. Informe o código de ativação atual.
5. Retorne ao aplicativo, confirme que associou o app ao agente e inicie a conversa.

**Importante sobre os números:** o aplicativo gera seu próprio identificador de instalação e um UUID de cliente. O identificador é persistido localmente e não representa o IMEI, o número de telefone, o número de série nem o endereço MAC físico do Xiaomi. O código de ativação exibido pelo serviço é um código temporário de vínculo; não o coloque em commits, prints públicos ou README.

Guia passo a passo: [docs/CONFIGURACAO-XIAOZHI.md](docs/CONFIGURACAO-XIAOZHI.md).

## Configuração do gateway opcional

O aplicativo pode funcionar com voz, avatar e memória local sem configurar o Worker. Para habilitar pesquisa, tutor ou memória semântica remota, siga o guia em:

    cloudflare/horacio-gateway/README.md

Não copie tokens reais para arquivos versionados. Use secrets do Wrangler e mantenha o tutor desativado até decidir conscientemente sobre cota e cobrança.

## Segurança e privacidade

- A chave de cifragem da memória local é criada e mantida pelo Android Keystore.
- A memória original permanece no armazenamento privado do aplicativo; o serviço vetorial opcional recebe vetores e IDs opacos, não o texto original como metadado.
- A visão depende de uma foto escolhida pelo usuário e de uma capacidade anunciada pelo servidor na sessão. Não existe captura permanente de câmera.
- Credenciais do XiaoZhi, Worker e Central não devem entrar no Git.
- Identificadores reais, código de ativação, endereços Tailscale, IPs privados, arquivos locais de configuração e backups foram excluídos da cópia pública.

Detalhes: [docs/SEGURANCA-E-PRIVACIDADE.md](docs/SEGURANCA-E-PRIVACIDADE.md).

## Estado e limitações conhecidas

- A compilação e os testes devem ser repetidos no ambiente de quem clonar o projeto.
- Recursos do XiaoZhi dependem do serviço e das capacidades anunciadas em cada sessão.
- A visão não funciona se o servidor não anunciar o endpoint/ferramenta esperado.
- Pesquisa, tutor e indexação semântica dependem de um Worker configurado separadamente.
- A integração opcional com a Central depende de infraestrutura privada compatível.
- O avatar e os recursos visuais aqui incluídos são os recursos de execução do app; os vídeos brutos e arquivos pessoais usados durante a criação foram excluídos.

## Material para estudar e apresentar

- [Arquitetura do aplicativo](docs/ARQUITETURA.md)
- [Glossário técnico em português](docs/TERMOS-TECNICOS.md)
- [Guia de estudo para escola e entrevista](docs/GUIA-DE-ESTUDO-ENTREVISTA.md)

## Licença

Nenhuma licença de código aberto foi definida para este repositório. A publicação permite visualizar o projeto e estudar sua estrutura, mas não concede automaticamente permissão para redistribuir o código ou os recursos visuais. Definir uma licença exige revisar a titularidade de todos os componentes e dependências.


## Validação executada na cópia de portfólio

Validação local em **22/12/2026**:

- Android: Gradle 9.3.1 com JDK 21; tarefas testDebugUnitTest e assembleDebug concluídas com **BUILD SUCCESSFUL** (43 tarefas executadas).
- Testes Android: **38 aprovados, 0 falhas, 0 erros**.
- Worker: **12 testes aprovados, 0 falhas** usando o test runner nativo do Node.js.
- APK debug gerado localmente: aproximadamente 25,4 MB. Ele não foi versionado nem publicado como release.

O build apresentou avisos não fatais sobre dois construtores antigos de Notification e uma diferença de versão do formato XML do SDK. A compilação e os testes concluíram com sucesso; os avisos continuam como itens de manutenção.

Para aprender a navegar no repositório online, veja também o [guia de primeiros passos no GitHub](docs/COMO-NAVEGAR-NO-GITHUB.md).
