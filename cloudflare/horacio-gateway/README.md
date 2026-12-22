# Horácio Gateway — Cloudflare Worker opcional

Este Worker complementa o aplicativo Android. Ele disponibiliza pesquisa web, tutor técnico e memória semântica. Não é necessário para a conversa por voz nem para a memória local.

## Rotas

| Método | Rota | Finalidade |
|---|---|---|
| GET | /health | Informa capacidades ativas |
| POST | /api/v1/search | Pesquisa web autenticada |
| POST | /api/v1/tutor | Pesquisa fontes e pede síntese ao Workers AI |
| POST | /api/v1/memory/upsert | Gera embedding e grava vetor + ID |
| POST | /api/v1/memory/search | Consulta semântica e retorna IDs |
| POST | /api/v1/memory/delete | Remove ID do índice vetorial |

As rotas POST privadas exigem Authorization: Bearer com HORACIO_CLIENT_TOKEN.

## Requisitos

- Conta Cloudflare habilitada para Workers.
- Wrangler CLI.
- Node.js com suporte ao test runner nativo.
- Workers AI para embeddings e tutor.
- Vectorize se desejar memória semântica.

O arquivo wrangler.jsonc não contém account_id e usa nomes demonstrativos. Ajuste os nomes dos recursos na sua própria conta antes de fazer deploy.

## Segredos

Configure o token do cliente como secret:

    npx wrangler secret put HORACIO_CLIENT_TOKEN

Provedores de pesquisa externos são opcionais:

    npx wrangler secret put TAVILY_API_KEY
    npx wrangler secret put MWMBL_API_KEY

Mwmbl pode ser usado sem chave no modo anônimo, sujeito aos limites do provedor. Tavily só deve ser configurado se você tiver uma credencial própria. Nunca grave os valores em wrangler.jsonc, README ou .dev.vars versionado.

O arquivo .dev.vars.example é apenas um modelo. Crie um arquivo .dev.vars local, preencha com credenciais de teste e mantenha-o fora do Git.

## Memória semântica

O código usa BGE-M3 e espera vetores com 1024 dimensões. Para habilitar Vectorize, crie um índice próprio compatível e atualize o nome em wrangler.jsonc. Exemplo de comando:

    npx wrangler vectorize create horacio-memory-demo --dimensions=1024 --metric=cosine

O app continua guardando o texto original da memória localmente. O Worker recebe o texto para gerar o embedding, mas grava no Vectorize apenas o vetor e metadados mínimos com o perfil e tipo do registro. A busca retorna IDs opacos, que o aplicativo resolve localmente.

## Tutor

O tutor começa desligado em wrangler.jsonc. Antes de habilitar, confirme o modelo, permissões, limites gratuitos, cobrança e política da conta. Só então altere TUTOR_ENABLED para true no seu ambiente e publique.

O tutor é uma ferramenta de apoio, não substitui normas oficiais, procedimentos da empresa ou profissional habilitado.

## Executar testes

Na pasta deste Worker:

    npm test

Os testes usam o módulo nativo node:test e mocks dos serviços externos.

## Publicar

Depois de configurar os recursos e secrets:

    npx wrangler deploy

Não publique o Worker deste repositório com as credenciais do projeto original. Crie seu próprio ambiente, token, índice e configuração.
