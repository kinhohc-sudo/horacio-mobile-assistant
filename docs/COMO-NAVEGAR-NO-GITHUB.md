# Como entrar no GitHub e encontrar o Horácio

## 1. Abrir o projeto

Use este endereço no navegador:

https://github.com/kinhohc-sudo/horacio-mobile-assistant

Você não precisa abrir o terminal nem instalar nada para ler o projeto.

## 2. O que aparece na página

- **README.md:** página de apresentação do projeto. É o primeiro lugar para começar.
- **horacio-mobile:** pasta com o código Android.
- **cloudflare:** pasta do gateway opcional.
- **docs:** documentação, arquitetura e guias de estudo.
- **gradle:** arquivos que ajudam a compilar o aplicativo.

## 3. Abrir o material de estudo

1. Na página do repositório, clique na pasta **docs**.
2. Clique em **GUIA-DE-ESTUDO-ENTREVISTA.md**.
3. O GitHub mostra o texto formatado, com títulos e perguntas.
4. Para voltar, use o caminho do repositório que aparece acima do arquivo.

Também vale abrir:
- **TERMOS-TECNICOS.md:** para aprender as siglas.
- **ARQUITETURA.md:** para entender como as partes conversam.
- **CONFIGURACAO-XIAOZHI.md:** para entender o código de ativação e o vínculo com o agente.

## 4. Ver o código

1. Entre na pasta **horacio-mobile**.
2. Abra **src**.
3. Entre em **main** e depois em **java/com/gbdstudio/horacio**.
4. Ali estão os arquivos Kotlin principais.

Comece por:
- **XiaoZhiVoiceClient.kt:** comunicação com o serviço XiaoZhi.
- **XiaoZhiIdentity.kt:** identidade criada para a instalação.
- **HoracioMcpTools.kt:** ferramentas MCP e memória.
- **XiaoZhiChatActivity.kt:** interface e avatar.

## 5. Baixar uma cópia para estudar no computador

1. Na página inicial do repositório, clique no botão verde **Code**.
2. Escolha **Download ZIP**.
3. Depois que baixar, clique com o botão direito no ZIP e escolha **Extrair tudo**.
4. Para apenas ler os arquivos, abra os documentos da pasta extraída.
5. Para compilar, abra a pasta extraída no Android Studio e siga o README.

Baixar o ZIP não altera o repositório online e não altera o projeto original.

## 6. O que evitar

- Não clique em Settings para tentar alterar configurações do repositório.
- Não publique tokens, códigos de ativação, arquivos local.properties ou dados do Xiaomi.
- Não edite o projeto original sem antes fazer uma cópia.
- Não envie um commit sem revisar a lista de arquivos que será publicada.

**Dica:** para começar a aprender, leia primeiro o README, depois o Guia de Estudo e por último o Glossário. Não precisa entender todos os arquivos Kotlin de uma vez.
