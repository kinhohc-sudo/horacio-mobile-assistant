import test from "node:test";
import assert from "node:assert/strict";
import worker from "../src/index.js";

const token = "horacio-private-test-token-0123456789";

test("health exposes only active capability flags", async () => {
  const response = await worker.fetch(new Request("https://test.workers.dev/health"), { TAVILY_API_KEY: "secret", AI: { run: async () => ({ response: "unused" }) } });
  assert.deepEqual(await response.json(), { service: "horacio-gateway", version: "2", search: true, searchProviders: ["mwmbl", "tavily"], tutor: false, semanticMemory: false });
});

test("search is private and rejects missing token", async () => {
  const response = await worker.fetch(new Request("https://test.workers.dev/api/v1/search", {
    method: "POST", body: JSON.stringify({ query: "NR10" }), headers: { "content-type": "application/json" },
  }), { HORACIO_CLIENT_TOKEN: token, TAVILY_API_KEY: "provider-key" });
  assert.equal(response.status, 401);
});

test("rejects malformed and oversized requests before contacting a provider", async () => {
  const env = { HORACIO_CLIENT_TOKEN: token, TAVILY_API_KEY: "provider-key" };
  const malformed = await worker.fetch(new Request("https://test.workers.dev/api/v1/search", {
    method: "POST", headers: { authorization: `Bearer ${token}` }, body: "{" }), env);
  assert.equal(malformed.status, 400);
  const tooLarge = await worker.fetch(new Request("https://test.workers.dev/api/v1/search", {
    method: "POST", headers: { authorization: `Bearer ${token}` }, body: "x".repeat(7_000) }), env);
  assert.equal(tooLarge.status, 413);
});

test("search normalizes provider results and drops unsafe URLs", async (t) => {
  const original = globalThis.fetch;
  globalThis.fetch = async () => new Response(JSON.stringify({ results: [
    { title: "Fonte", url: "https://example.org/ref", content: "Trecho" },
    { title: "Inseguro", url: "javascript:alert(1)", content: "x" },
  ] }), { status: 200 });
  t.after(() => { globalThis.fetch = original; });
  const response = await worker.fetch(new Request("https://test.workers.dev/api/v1/search", {
    method: "POST", headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify({ query: "teste", limit: 4 }),
  }), { HORACIO_CLIENT_TOKEN: token, TAVILY_API_KEY: "provider-key", SEARCH_PROVIDER_ORDER: "tavily" });
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { provider: "tavily", results: [{ title: "Fonte", url: "https://example.org/ref", snippet: "Trecho" }] });
});

test("SearXNG normalizes JSON results, enforces HTTPS, and can pass a private endpoint token", async (t) => {
  const original = globalThis.fetch;
  globalThis.fetch = async (url, options) => {
    assert.equal(new URL(url).pathname, "/search");
    assert.equal(new URL(url).searchParams.get("format"), "json");
    assert.equal(new URL(url).searchParams.get("language"), "pt-BR");
    assert.equal(options.headers.authorization, "Bearer private-test-token");
    return new Response(JSON.stringify({ results: [
      { title: "Manual técnico", url: "https://fabricante.example/manual", content: "Dados do equipamento" },
      { title: "URL insegura", url: "http://fabricante.example", content: "descartada" },
    ] }), { status: 200 });
  };
  t.after(() => { globalThis.fetch = original; });
  const { searchSearxng } = await import("../src/index.js").then((module) => module.__test);
  assert.deepEqual(await searchSearxng("modelo X", 5, "https://search.example/", "private-test-token"), [
    { title: "Manual técnico", url: "https://fabricante.example/manual", snippet: "Dados do equipamento" },
  ]);
  await assert.rejects(searchSearxng("modelo X", 5, "http://search.example", ""), /HTTPS/);
});

test("Mwmbl normalizes its anonymous API response and discards non-HTTPS sources", async (t) => {
  const original = globalThis.fetch;
  globalThis.fetch = async (url) => {
    assert.equal(new URL(url).origin, "https://api.mwmbl.org");
    assert.equal(new URL(url).pathname, "/api/v2/search/");
    assert.equal(new URL(url).searchParams.get("q"), "equipamento de teste");
    return new Response(JSON.stringify({ results: [
      { title: "Página do fabricante", url: "https://maker.example/support", content: "Página de suporte" },
      { title: "Inseguro", url: "http://maker.example", content: "descartado" },
    ] }), { status: 200 });
  };
  t.after(() => { globalThis.fetch = original; });
  const { searchMwmbl } = await import("../src/index.js").then((module) => module.__test);
  assert.deepEqual(await searchMwmbl("equipamento de teste", 5), [
    { title: "Página do fabricante", url: "https://maker.example/support", snippet: "Página de suporte" },
  ]);
});

test("Mwmbl sends an optional provider key without exposing it in responses", async (t) => {
  const original = globalThis.fetch;
  globalThis.fetch = async (url, options) => {
    assert.equal(new URL(url).searchParams.has("api_key"), false);
    assert.equal(options.headers["X-API-Key"], "private-mwmbl-key");
    return new Response(JSON.stringify({ results: [
      { title: "Fonte", url: "https://example.org/source", content: "Trecho" },
    ] }), { status: 200 });
  };
  t.after(() => { globalThis.fetch = original; });
  const response = await worker.fetch(new Request("https://test.workers.dev/api/v1/search", {
    method: "POST", headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify({ query: "consulta com chave" }),
  }), { HORACIO_CLIENT_TOKEN: token, MWMBL_API_KEY: "private-mwmbl-key" });
  assert.equal(response.status, 200);
  const raw = await response.text();
  assert.doesNotMatch(raw, /private-mwmbl-key/);
});

test("search uses free Mwmbl first and does not call configured Tavily when it succeeds", async (t) => {
  const original = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url) => {
    calls.push(String(url));
    if (String(url) === "https://api.tavily.com/search") return new Response("upstream failure", { status: 503 });
    return new Response(JSON.stringify({ results: [
      { title: "Fabricante — suporte", url: "https://maker.example/manual", content: "Manual do equipamento" },
    ] }), { status: 200 });
  };
  t.after(() => { globalThis.fetch = original; });
  const response = await worker.fetch(new Request("https://test.workers.dev/api/v1/search", {
    method: "POST", headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify({ query: "equipamento teste" }),
  }), { HORACIO_CLIENT_TOKEN: token, TAVILY_API_KEY: "provider-key" });
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), {
    provider: "mwmbl",
    results: [{ title: "Fabricante — suporte", url: "https://maker.example/manual", snippet: "Manual do equipamento" }],
  });
  assert.equal(calls.length, 1);
  assert.match(calls[0], /^https:\/\/api\.mwmbl\.org\/api\/v2\/search/);
});

test("search falls back to configured SearXNG after Tavily fails", async (t) => {
  const original = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url) => {
    calls.push(String(url));
    if (String(url) === "https://api.tavily.com/search") return new Response("upstream failure", { status: 503 });
    return new Response(JSON.stringify({ results: [
      { title: "Catálogo", url: "https://fabricante.example/catalogo", content: "Especificações do modelo" },
    ] }), { status: 200 });
  };
  t.after(() => { globalThis.fetch = original; });
  const response = await worker.fetch(new Request("https://test.workers.dev/api/v1/search", {
    method: "POST", headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify({ query: "equipamento X" }),
  }), { HORACIO_CLIENT_TOKEN: token, TAVILY_API_KEY: "provider-key", SEARXNG_BASE_URL: "https://search.example", SEARCH_PROVIDER_ORDER: "tavily,searxng" });
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), {
    provider: "searxng",
    results: [{ title: "Catálogo", url: "https://fabricante.example/catalogo", snippet: "Especificações do modelo" }],
  });
  assert.equal(calls.length, 2);
});

test("tutor uses its own AI binding and returns scoped source references", async (t) => {
  const original = globalThis.fetch;
  globalThis.fetch = async () => new Response(JSON.stringify({ results: [
    { title: "Manual oficial", url: "https://example.org/manual", content: "Conteúdo da referência" },
  ] }), { status: 200 });
  t.after(() => { globalThis.fetch = original; });
  const ai = { run: async (model, input) => {
    assert.equal(model, "@cf/openai/gpt-oss-20b");
    assert.match(input.messages[0].content, /elétrica/);
    return { response: "Consulte o manual e siga o procedimento de segurança." };
  } };
  const response = await worker.fetch(new Request("https://test.workers.dev/api/v1/tutor", {
    method: "POST", headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify({ question: "Como avaliar isso?", specialty: "eletrica" }),
  }), { HORACIO_CLIENT_TOKEN: token, TAVILY_API_KEY: "provider-key", AI: ai, TUTOR_ENABLED: "true" });
  const data = await response.json();
  assert.equal(response.status, 200);
  assert.equal(data.answer, "Consulte o manual e siga o procedimento de segurança.");
  assert.equal(data.sources[0].title, "Manual oficial");
});


test("private semantic memory indexes opaque IDs and returns no stored fact text", async () => {
  const vectors = new Map();
  const calls = [];
  const env = {
    HORACIO_CLIENT_TOKEN: token,
    AI: { run: async (model, input) => {
      assert.equal(model, "@cf/baai/bge-m3");
      assert.equal(input.text.length, 1);
      return { data: [Array(1024).fill(0.125)] };
    } },
    MEMORY_VECTORIZE: {
      upsert: async (items) => { calls.push("upsert"); for (const item of items) vectors.set(item.id, item); return { mutationId: "test" }; },
      query: async (values, options) => { calls.push("query"); assert.equal(values.length, 1024); assert.equal(options.topK, 3); return { matches: [{ id: "a1b2c3d4", score: 0.91 }] }; },
      deleteByIds: async (ids) => { calls.push("delete"); ids.forEach(id => vectors.delete(id)); return { mutationId: "test" }; },
    },
  };
  const headers = { authorization: `Bearer ${token}`, "content-type": "application/json" };
  const upsert = await worker.fetch(new Request("https://test.workers.dev/api/v1/memory/upsert", {
    method: "POST", headers, body: JSON.stringify({ id: "a1b2c3d4", text: "O Horácio aprende fatos técnicos privados." }),
  }), env);
  assert.equal(upsert.status, 200);
  assert.deepEqual(await upsert.json(), { saved: true, id: "a1b2c3d4" });
  assert.equal(vectors.get("a1b2c3d4").values.length, 1024);
  assert.deepEqual(vectors.get("a1b2c3d4").metadata, { profile_id: "horacio", record_type: "fact" });
  assert.equal(JSON.stringify(vectors.get("a1b2c3d4")).includes("O Horácio aprende"), false);

  const search = await worker.fetch(new Request("https://test.workers.dev/api/v1/memory/search", {
    method: "POST", headers, body: JSON.stringify({ query: "memória técnica", limit: 3 }),
  }), env);
  assert.equal(search.status, 200);
  assert.deepEqual(await search.json(), { results: [{ id: "a1b2c3d4", score: 0.91 }] });

  const remove = await worker.fetch(new Request("https://test.workers.dev/api/v1/memory/delete", {
    method: "POST", headers, body: JSON.stringify({ id: "a1b2c3d4" }),
  }), env);
  assert.equal(remove.status, 200);
  assert.deepEqual(await remove.json(), { deleted: true, id: "a1b2c3d4" });
  assert.equal(vectors.size, 0);
  assert.deepEqual(calls, ["upsert", "query", "delete"]);
});

test("private semantic memory rejects missing authorization and sensitive facts", async () => {
  const env = {
    HORACIO_CLIENT_TOKEN: token,
    AI: { run: async () => ({ data: [Array(1024).fill(0)] }) },
    MEMORY_VECTORIZE: { upsert: async () => { throw new Error("must not be called"); } },
  };
  const unauthorized = await worker.fetch(new Request("https://test.workers.dev/api/v1/memory/upsert", {
    method: "POST", headers: { "content-type": "application/json" },
    body: JSON.stringify({ id: "a1b2c3d4", text: "fato de teste" }),
  }), env);
  assert.equal(unauthorized.status, 401);
  const sensitive = await worker.fetch(new Request("https://test.workers.dev/api/v1/memory/upsert", {
    method: "POST", headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify({ id: "a1b2c3d4", text: "Minha senha é exemplo123" }),
  }), env);
  assert.equal(sensitive.status, 400);
  assert.deepEqual(await sensitive.json(), { error: "invalid_memory" });
});
