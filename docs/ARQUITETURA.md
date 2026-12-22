# Arquitetura do Horácio

## 1. Camada Android

O módulo horacio-mobile concentra a interface, a identidade de instalação, o ciclo de vida da conversa, o avatar e a integração com o serviço XiaoZhi.

### Componentes principais

- **XiaoZhiChatActivity:** tela Compose, alternância entre avatar e conversa, controles, configurações e seleção manual de imagem.
- **XiaoZhiVoiceClient:** cliente de rede e coordenador da sessão. Faz o cadastro OTA, abre WebSocket, encaminha áudio e mensagens e trata eventos.
- **XiaoZhiIdentity:** gera o identificador próprio da instalação e guarda a configuração cifrada.
- **XiaoZhiAudio:** trata o envio e recebimento do áudio da conversa.
- **VoiceGate / VoiceRuntime:** controlam estados de voz e disponibilidade do runtime.
- **HoracioMcpTools:** registra e executa ferramentas MCP do Horácio.
- **HoracioMemoryStore:** persiste fatos locais cifrados.
- **XiaoZhiPhotoVision:** trata a foto anexada e valida a capacidade de visão anunciada pelo servidor.
- **PlaybackMouth / AvatarBlinkTiming:** controlam estados da boca e temporização das piscadas.

## 2. Fluxo de cadastro e vínculo

1. O app cria uma identidade aleatória por instalação: um identificador de dispositivo próprio e um UUID de cliente.
2. A configuração é persistida no armazenamento privado, cifrada com AES-GCM usando chave do Android Keystore.
3. Ao tocar em Atualizar vínculo, o cliente faz uma requisição HTTP ao endpoint OTA do XiaoZhi, enviando os cabeçalhos de identificação do cliente.
4. O servidor retorna a configuração de comunicação e, quando necessário, um código temporário de ativação.
5. A pessoa associa esse código ao agente no Console XiaoZhi e confirma o vínculo no aplicativo.

O identificador enviado pelo app é sintético e pertence à instalação do aplicativo. Ele não lê o MAC físico ou IMEI do Xiaomi.

## 3. Sessão de voz

Após a ativação e confirmação do agente, o cliente abre um WebSocket seguro. O protocolo carrega mensagens JSON de controle e pacotes binários de áudio.

O cliente envia um hello com informações de transporte e parâmetros de áudio. Durante a sessão, recebe eventos de estado, mensagens de texto, solicitações de ferramentas MCP e segmentos de áudio.

O código mantém controle de geração da sessão e filas limitadas para reduzir o risco de processar pacotes atrasados depois de uma reconexão.

## 4. Avatar

O avatar tem duas apresentações principais:

- **Repouso:** vídeo curto em loop, sem som.
- **Conversa:** sprite de boca fechada, fala ou abertura ampla, com sobreposição de piscada.

O nível de abertura da boca é calculado a partir do áudio que o player está reproduzindo, com suavização e histerese para evitar mudanças visuais rápidas. O objetivo é aproximar o movimento da boca do áudio audível, e não apenas do estado abstrato de “falando”.

## 5. Ferramentas MCP

O app responde a solicitações JSON-RPC encaminhadas pelo serviço XiaoZhi.

- initialize: informa versão e capacidades do servidor MCP do app.
- tools/list: anuncia as ferramentas disponíveis na sessão.
- tools/call: executa uma ferramenta solicitada, após verificar permissões e argumentos.

As ferramentas locais incluem guardar, consultar, listar e esquecer fatos. As chamadas de pesquisa e tutor só aparecem quando um gateway está configurado. As ferramentas de visão só aparecem quando a capacidade correspondente foi anunciada pelo servidor na sessão.

## 6. Memória

A memória local não é uma cópia integral da conversa. O app guarda fatos curtos, sujeitos a validação e regras explícitas de permissão.

O conteúdo é protegido por AES-GCM. A chave é mantida no Android Keystore e o arquivo cifrado fica no armazenamento privado do aplicativo.

Quando o Worker semântico está configurado, o app pode enviar texto para gerar um embedding. O Worker grava o vetor e um ID opaco no Vectorize. O texto original permanece local; uma busca vetorial retorna IDs, que o app resolve na memória local.

## 7. Gateway opcional

O Worker Cloudflare pode oferecer três serviços independentes:

1. Pesquisa web, normalizando resultados e aceitando somente URLs HTTPS.
2. Tutor técnico, que usa fontes de pesquisa e Workers AI quando explicitamente habilitado.
3. Memória semântica, usando embeddings BGE-M3 e Vectorize.

As rotas privadas exigem um token Bearer. O arquivo wrangler.jsonc da cópia pública não contém account_id e usa nomes demonstrativos. O deploy requer recursos e secrets configurados pelo proprietário.

## 8. Limites arquiteturais

- O aplicativo não implementa o modelo de linguagem XiaoZhi.
- O aplicativo não substitui o Console ou os serviços de voz do XiaoZhi.
- O tutor não é garantia de orientação técnica correta; fontes e contexto precisam ser conferidos.
- A memória semântica remota é opcional. Sem gateway, a memória local continua disponível.
- A Central Lilo é uma integração externa privada, não incluída como backend neste repositório.
