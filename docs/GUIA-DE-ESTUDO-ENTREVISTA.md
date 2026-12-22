# Guia de estudo — Projeto Horácio

Este documento serve para estudar o próprio projeto, explicar seu funcionamento na escola e apresentá-lo em uma entrevista. A ideia não é decorar siglas: é saber explicar o problema, a arquitetura, as escolhas e os limites.

## 1. Explicação de 30 segundos

“Desenvolvi e adaptei um aplicativo Android chamado Horácio, um cliente de voz com avatar próprio integrado ao serviço XiaoZhi. O app usa Kotlin e Jetpack Compose, mantém uma sessão de voz por WebSocket, sincroniza o avatar com o áudio e oferece ferramentas MCP. Também implementei memória local protegida com Android Keystore e integrações opcionais para pesquisa, tutor técnico e visão por foto.”

## 2. Explicação de dois minutos

“O Horácio surgiu para transformar um cliente Android em um companheiro de voz com identidade visual própria. O aplicativo faz o cadastro no serviço XiaoZhi, recebe as configurações da sessão e abre uma conexão WebSocket segura. Por essa conexão passam mensagens de controle, eventos e áudio.

Na interface, usei Kotlin com Jetpack Compose. O avatar tem um vídeo de espera sem som e imagens de diferentes posições da boca. Durante a fala, o app mede a energia do áudio que está sendo reproduzido e usa esse nível para alternar os sprites, com suavização para evitar movimentos bruscos.

Também existe uma camada MCP. O app informa quais ferramentas oferece e recebe chamadas estruturadas. Isso permite guardar, consultar, listar e apagar fatos da memória privada. A memória local usa AES-GCM e uma chave mantida pelo Android Keystore. A pesquisa, o tutor e a memória semântica remota são opcionais e dependem de um Worker configurado separadamente.

Um cuidado importante foi não tratar o celular como se fosse uma placa ESP32: o app cria um identificador próprio de instalação e usa o código de ativação retornado pelo XiaoZhi para fazer o vínculo com o agente no Console.”

## 3. O que você pode dizer que desenvolveu

Use uma descrição honesta e específica:

- Adaptação e estruturação de um cliente Android para a identidade do Horácio.
- Interface de avatar e conversa construída com Jetpack Compose.
- Integração de voz com o serviço XiaoZhi por WebSocket.
- Fluxo de ativação e associação do aplicativo a um agente.
- Estados de avatar, animação de espera, piscada e sincronização de boca com áudio.
- Ferramentas MCP para memória local e serviços opcionais.
- Camada de memória com cifragem AES-GCM e Android Keystore.
- Integração opcional com Worker para pesquisa, tutor e busca semântica.

Não diga que criou o modelo de IA, o serviço XiaoZhi, o Android, o Kotlin ou o protocolo MCP. Esses são serviços, plataformas, linguagens ou padrões que o aplicativo integra.

## 4. Perguntas que podem aparecer

### Por que usar WebSocket em vez de fazer tudo com HTTP?

HTTP é ótimo para requisições pontuais, como pedir uma configuração. Uma conversa de voz precisa de comunicação contínua nos dois sentidos: o cliente envia áudio e o servidor pode retornar eventos e áudio durante a mesma sessão. WebSocket evita abrir uma requisição nova para cada pedaço da conversa.

### O que é MCP e por que você usou?

MCP é um padrão para descobrir e chamar ferramentas. O aplicativo anuncia ferramentas em tools/list e recebe solicitações em tools/call. Isso separa a capacidade oferecida pelo app do modelo de IA que decide quando chamar a ferramenta.

### Como a memória é protegida?

O app cria uma chave no Android Keystore e cifra o conteúdo com AES-GCM. A chave não é gravada como texto no projeto. O arquivo persistido contém dados cifrados. A memória é composta por fatos curtos, não por uma cópia integral de todas as conversas.

### Qual é a diferença entre o Device ID e o código de ativação?

O Device ID identifica a instalação e é criado aleatoriamente pelo aplicativo. O código de ativação é devolvido pelo servidor XiaoZhi para fazer o vínculo do dispositivo com a conta e o agente no Console. Nenhum dos dois exige publicar o IMEI ou o MAC físico do telefone.

### O que acontece com uma foto anexada?

A pessoa escolhe a imagem manualmente. O cliente só prepara a ferramenta de visão se o servidor anunciar essa capacidade na sessão. Não existe captura contínua da câmera. A foto é tratada como material temporário da conversa.

### O que é o Gateway?

É um serviço intermediário opcional. O app chama o Worker com autenticação; o Worker aplica validações e chama o serviço de pesquisa, o modelo de tutor ou o mecanismo vetorial. A memória local continua funcionando mesmo quando o gateway não está configurado.

### O que você faria para levar o projeto à produção?

Eu faria revisão completa de segurança e licenças, testes em diferentes versões e fabricantes Android, métricas e logs sem dados sensíveis, gestão formal de secrets, assinatura de release, testes de reconexão, testes de acessibilidade e uma política clara de retenção e consentimento para dados e fotos.

## 5. Fluxo mental para explicar a arquitetura

1. **Interface:** a pessoa toca no app, vê o avatar e escolhe iniciar a conversa.
2. **Identidade:** o app usa o identificador local da instalação e confirma o vínculo com o agente.
3. **Rede:** o cliente abre WebSocket seguro com XiaoZhi.
4. **Voz:** áudio e eventos circulam pela sessão.
5. **Ferramentas:** MCP permite ao serviço solicitar uma ação estruturada no app.
6. **Memória:** o app valida, cifra e guarda fatos localmente.
7. **Serviços opcionais:** pesquisa, tutor e vetores passam pelo gateway configurado.

## 6. Termos para revisar antes da entrevista

- Kotlin e Jetpack Compose.
- Activity, Service e ciclo de vida Android.
- HTTP, WebSocket, TLS e WSS.
- JSON-RPC 2.0 e MCP.
- OTA, Device ID, Client ID e código de ativação.
- Codec Opus, RMS e lip-sync.
- Android Keystore, AES-GCM e Bearer token.
- Gateway, Worker, embedding e Vectorize.

Consulte o [glossário técnico](TERMOS-TECNICOS.md) para as definições.

## 7. Demonstração prática

Antes de apresentar:

1. Abra o app e mostre o avatar em repouso.
2. Inicie uma conversa e mostre a mudança de estado visual.
3. Abra a transcrição e mostre a interface de conversa.
4. Mostre onde anexaria uma foto, sem usar imagem pessoal de outra pessoa.
5. Abra o código e aponte o cliente de voz, o armazenamento de identidade e as ferramentas MCP.
6. Mostre os testes unitários e explique o que eles validam.

Não prometa visão, pesquisa, tutor ou memória semântica em tempo real sem antes confirmar as integrações e os serviços externos.

## 8. Seu roteiro de estudo

- Primeiro: leia o README e consiga contar o que o app faz sem olhar.
- Segundo: leia ARQUITETURA.md e desenhe o fluxo em uma folha.
- Terceiro: revise este glossário e explique cada termo com suas palavras.
- Quarto: abra XiaoZhiVoiceClient e identifique cadastro, conexão, envio e recebimento.
- Quinto: abra HoracioMcpTools e identifique tools/list e tools/call.
- Sexto: abra XiaoZhiIdentity e HoracioMemoryStore e explique como a memória é protegida.
- Sétimo: execute os testes e anote o resultado real da sua máquina.

O objetivo é conseguir responder “onde isso acontece no código?” e navegar até o arquivo certo — não decorar um discurso.


## 9. Resultado real da validação desta cópia

Em 22/12/2026, a cópia sanitizada de portfólio foi compilada no Windows:

- Gradle: BUILD SUCCESSFUL, 43 tarefas executadas.
- Testes Android: 38 aprovados, 0 falhas e 0 erros.
- Worker Cloudflare: 12 aprovados, 0 falhas.
- APK debug: gerado localmente, aproximadamente 25,4 MB; não foi incluído no Git.

Há avisos não fatais sobre construtores antigos de Notification e a versão do formato XML do SDK. Eles não impediram a compilação ou os testes.
