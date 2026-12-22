# Segurança e privacidade

## Identidade de instalação

O app gera um identificador de dispositivo aleatório e um UUID de cliente. Eles não são obtidos do IMEI, telefone, número de série nem MAC físico do Xiaomi. A identidade é criada por instalação e armazenada localmente.

## Armazenamento local

A classe XiaoZhiIdentity usa Android Keystore para manter uma chave AES. O arquivo de configuração é cifrado com AES/GCM/NoPadding. O conteúdo cifrado é armazenado no diretório privado do aplicativo.

A memória local também usa proteção criptográfica. O app limita as operações de escrita e exclusão às condições definidas pelas regras de memória e pelas solicitações explícitas.

## Foto e visão

A pessoa escolhe uma imagem manualmente. O app prepara a foto e só a envia quando a sessão ativa anuncia a ferramenta e os dados de acesso de visão. Não há captura permanente nem upload automático de imagens da galeria.

A foto preparada é tratada como conteúdo temporário da sessão e é limpa quando a conversa é encerrada ou o contexto é redefinido.

## Serviços externos

- A conversa de voz trafega pelo serviço XiaoZhi via WebSocket seguro.
- A pesquisa e o tutor são serviços opcionais no Worker Horácio.
- A memória semântica remota é opcional e guarda vetores e IDs opacos.
- A Central Lilo é uma integração privada independente, não incluída no backend público deste repositório.

## O que nunca deve ser enviado ao Git

- Tokens de acesso, API keys e segredos Bearer.
- Arquivos .dev.vars, .env e configurações locais.
- Conta Cloudflare, cache do Wrangler ou arquivo wrangler-account.json.
- Chaves privadas, certificados, keystores e arquivos PKCS#12.
- Identificadores reais de aparelhos, activation codes e hostnames Tailscale.
- Backups, bancos de dados locais, logs pessoais e arquivos de mídia bruta privados.

O .gitignore cobre os principais padrões, mas ele não substitui uma revisão antes de cada commit.

## Limites

O Android Keystore protege a chave no dispositivo, mas não transforma o app em um cofre infalível. Um aparelho comprometido, depuração indevida ou exposição de logs pode reduzir a segurança. Revise permissões, endpoints e secrets antes de instalar ou implantar em produção.

Este projeto é experimental e não deve ser tratado como produto de segurança certificado.
