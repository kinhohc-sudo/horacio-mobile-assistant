# Glossário técnico do Horácio

## Android e aplicativo

**Android:** sistema operacional móvel no qual o Horácio é executado.

**Kotlin:** linguagem usada para implementar a lógica do aplicativo Android.

**Jetpack Compose:** toolkit declarativo usado para construir a interface. Em vez de montar a tela manualmente em cada alteração, o código descreve o estado visual e a interface reage às mudanças.

**Activity:** componente Android que representa uma tela ou ponto de entrada de interface.

**Service:** componente que executa trabalho sem depender diretamente de uma tela visível. O projeto usa serviços para partes do runtime de voz.

**AndroidManifest.xml:** arquivo que declara componentes, permissões e configurações do aplicativo.

**Ciclo de vida:** sequência de estados pelos quais uma Activity ou Service passa quando o usuário abre, minimiza, retoma ou fecha o app.

## Identidade e ativação XiaoZhi

**OTA (Over The Air):** endpoint de configuração consultado pela rede para receber informações necessárias ao funcionamento do cliente.

**Device ID:** identificador da instalação do Horácio. Neste projeto ele é gerado aleatoriamente e não representa o identificador físico do Xiaomi.

**Client ID:** UUID que identifica a instância do cliente.

**Código de ativação:** código temporário retornado pelo serviço XiaoZhi para associar o dispositivo à conta e ao agente no Console.

**WebSocket:** conexão de rede persistente e bidirecional. É útil para uma conversa em tempo real porque cliente e servidor podem enviar mensagens sem abrir uma nova requisição HTTP para cada evento.

**TLS:** protocolo criptográfico que protege a comunicação em trânsito. WSS significa WebSocket protegido por TLS; HTTPS é HTTP protegido por TLS.

## Voz e avatar

**Opus:** codec de áudio usado para transportar voz com eficiência.

**TTS (Text-to-Speech):** conversão de texto em fala.

**RMS (Root Mean Square):** medida da energia média de um sinal. No Horácio, o nível do áudio reproduzido ajuda a selecionar o estado visual da boca.

**Lip-sync:** sincronização visual da boca do avatar com a fala reproduzida.

**Sprite:** imagem preparada para representar um estado visual, como boca fechada ou aberta.

**Histerese:** técnica que evita oscilações rápidas entre estados quando um valor está perto do limite de decisão.

## Ferramentas e integração com IA

**MCP (Model Context Protocol):** protocolo que permite anunciar ferramentas e receber chamadas estruturadas para executá-las.

**JSON-RPC 2.0:** formato de mensagens para chamadas e respostas remotas. O MCP deste projeto usa esse formato nas mensagens de ferramentas.

**tools/list:** método que lista as ferramentas disponíveis e seus esquemas de entrada.

**tools/call:** método que solicita a execução de uma ferramenta específica.

**Gateway:** serviço intermediário que recebe uma solicitação do aplicativo, aplica autenticação e encaminha a operação a outro provedor.

**Worker:** função executada na infraestrutura Cloudflare Workers. No projeto, o Worker é opcional e disponibiliza pesquisa, tutor e operações de memória semântica.

**Embedding:** representação numérica de um texto, usada para comparar significado sem depender somente da igualdade literal das palavras.

**Vectorize:** serviço de armazenamento e consulta de vetores da Cloudflare.

## Segurança e dados

**Android Keystore:** área protegida do Android para criação e uso de chaves criptográficas.

**AES-GCM:** modo autenticado de cifragem simétrica. Protege confidencialidade e permite detectar alterações no conteúdo cifrado.

**Bearer token:** credencial enviada no cabeçalho Authorization para provar que o cliente está autorizado a chamar uma API.

**Secret:** valor confidencial, como token ou chave de API, que deve ser armazenado como variável protegida e nunca em código público.

**Dados em repouso:** dados guardados em disco ou armazenamento local.

**Dados em trânsito:** dados enviados pela rede entre aplicativo, servidor e serviços externos.

## Como explicar em entrevista

O Horácio é um cliente Android que usa WebSocket seguro para manter uma sessão de voz. A interface é feita em Kotlin e Jetpack Compose. O avatar sincroniza a boca com o áudio reproduzido. O app expõe ferramentas MCP para memória e integrações opcionais. A memória local é cifrada pelo Android Keystore; serviços externos só são chamados quando configurados e quando a funcionalidade exige.
