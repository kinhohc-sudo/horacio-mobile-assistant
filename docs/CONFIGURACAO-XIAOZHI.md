# Configuração do Horácio no Xiaomi e vínculo com XiaoZhi

Este guia descreve a configuração do aplicativo Horácio Mobile. Os nomes e a disposição dos botões do Console podem mudar; siga também as instruções atuais exibidas pelo próprio serviço.

## 1. O que precisa estar pronto

- Aplicativo Horácio instalado em um Android.
- Internet disponível no aparelho.
- Conta no serviço XiaoZhi.
- Um agente criado no Console XiaoZhi, por exemplo, o agente chamado Horácio.

## 2. Solicitar o código de ativação

1. Abra o app Horácio.
2. Acesse os controles do app. Na tela principal, a área do avatar também aceita toque longo para abrir as configurações.
3. Toque em **Atualizar vínculo**.
4. O cliente solicita o cadastro ao serviço OTA XiaoZhi.
5. Se o serviço exigir ativação, o código de ativação aparece na tela do app.

Se o serviço já considerar o aparelho ativado, pode não haver novo código. Não reutilize códigos antigos de prints ou conversas anteriores.

## 3. Associar ao agente no Console

1. Abra o [Console XiaoZhi](https://xiaozhi.me/console/agents).
2. Entre na conta correta.
3. Abra o agente desejado ou a área de gerenciamento de dispositivos.
4. Escolha a opção de adicionar/vincular dispositivo.
5. Digite o código de ativação que está sendo exibido agora no Horácio.
6. Conclua a confirmação no Console.
7. Volte ao app e marque a confirmação de que associou o aplicativo ao agente.

O app só libera a conversa depois de receber o estado de ativação e da confirmação do agente.

## 4. Qual número é qual?

Há três identificadores diferentes que não devem ser confundidos:

| Identificador | Origem | Para que serve |
|---|---|---|
| Device ID do app | Gerado aleatoriamente na primeira inicialização | Identifica a instalação perante o serviço |
| Client ID | UUID gerado pelo app | Identifica a instância lógica do cliente |
| Código de ativação | Retornado pelo serviço XiaoZhi | Permite vincular o dispositivo à conta/agente no Console |

O Device ID do app é formatado de maneira semelhante a um endereço MAC, mas é sintético. **Não é o MAC físico, IMEI, número de série ou número de telefone do Xiaomi.** O proprietário não precisa copiar o identificador de hardware do celular para o projeto.

O código de ativação é temporário e deve ser usado somente no Console. Não o publique no GitHub nem o envie em prints públicos.

## 5. Iniciar a conversa

Depois do vínculo:

1. Retorne à tela do avatar.
2. Toque no botão de microfone para iniciar a conversa por voz.
3. Autorize o microfone e as notificações, se o Android solicitar.
4. Use o botão de parar para encerrar a sessão.
5. O botão de conversa abre a transcrição; o botão de foto permite anexar uma imagem escolhida manualmente.

## 6. Configurações opcionais

### Gateway Horácio

O endereço HTTPS do Worker e o token do Horácio são opcionais. Eles habilitam as ferramentas de busca, tutor e memória semântica remota. O token deve ser colado apenas no campo protegido do aplicativo, nunca em arquivos versionados.

### Central privada

A conexão à Central Lilo é opcional e depende de uma infraestrutura privada compatível, normalmente acessível por Tailscale. Para configurar outra Central, use apenas o endereço privado e o token fornecidos pelo administrador dessa infraestrutura. Não publique o hostname privado.

## 7. Problemas comuns

**O código não aparece:** toque em Atualizar vínculo e confira a internet. Se o serviço já tiver ativado a instalação, o retorno pode não conter um novo código.

**O Console diz que o código expirou:** solicite um código novo pelo aplicativo. Não reutilize o anterior.

**O app informa que precisa confirmar o agente:** conclua a associação no Console e marque a confirmação no aplicativo.

**A conversa não inicia:** confira a ativação, a confirmação do agente, a permissão de microfone, a rede e a disponibilidade do serviço XiaoZhi.

**A visão não aparece:** o recurso só fica disponível quando o servidor anuncia a ferramenta e o endpoint de visão na sessão atual. Escolher uma foto não garante que o servidor terá capacidade de analisá-la.

## Referência oficial

- [XiaoZhi — Connect and bind your device](https://docs.xiaozhi.me/en/getting-started/wifi-and-binding.html)
- [XiaoZhi — Getting started](https://docs.xiaozhi.me/en/getting-started/)
