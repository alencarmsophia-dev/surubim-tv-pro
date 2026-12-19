'use strict';
const { execSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const GEMINI_API_KEY = String(process.env.GEMINI_API_KEY || '').trim();
const GEMINI_MODEL = String(process.env.GEMINI_MODEL || '').trim();
const SUPABASE_URL = String(process.env.SUPABASE_URL || '').trim().replace(/\/+$/, '');
const SERVICE_KEY = String(process.env.SUPABASE_SERVICE_ROLE_KEY || '').trim();
const BOT_TOKEN = String(process.env.TELEGRAM_BOT_TOKEN || '').trim();
const CHAT_ID = String(process.env.TELEGRAM_CHAT_ID || '').trim();
const IS_MANUAL = process.env.GITHUB_EVENT_NAME === 'workflow_dispatch' || !process.env.GITHUB_ACTIONS;

const args = process.argv.slice(2);
const getArg = (flag, fallback = '') => {
  const hit = args.find(a => a.startsWith(flag + '='));
  return hit ? hit.slice(flag.length + 1).trim() : fallback;
};
const MODE = getArg('--mode', 'ops'); // 'ops' | 'code'
const REPO_NAME = getArg('--repo', process.env.GITHUB_REPOSITORY ? process.env.GITHUB_REPOSITORY.split('/').pop() : 'surubim');
const BRANCH_NAME = String(process.env.GITHUB_REF_NAME || '').trim();

function repoFocusHint(repo) {
  const r = String(repo || '').toLowerCase();
  if (r.includes('tv-pro')) return 'Foco extra: Android TV 1 GB RAM (evitar OOM, leaks de Glide/ExoPlayer, travamento de animação D-Pad/Top 10, bloqueio na main thread e pré-carregamento TMDB).';
  if (r.includes('webos') || r.includes('tizen')) return 'Foco extra: Smart TV (webOS/Tizen) com RAM muito limitada, navegação por controle remoto e compatibilidade ES5/ES6.';
  if (r.includes('control')) return 'Foco extra: app Android de controle remoto Wi-Fi (sockets/UDP/TCP, reconexão limpa, zero crash em background).';
  if (r.includes('apps')) return 'Foco extra: paridade painel/index.html vs app/src/painel/assets/index.html, UX mobile e zero XSS.';
  if (r.includes('online')) return 'Foco extra: limite rígido de 12 funções Vercel Hobby, timeout de 10s e Supabase Free Tier.';
  return 'Foco extra: estabilidade, performance R$ 0 e zero pontas soltas.';
}

function sbHeaders(extra = {}) {
  return Object.assign({ apikey: SERVICE_KEY, Authorization: 'Bearer ' + SERVICE_KEY }, extra);
}

async function sbRest(restPath) {
  if (!SUPABASE_URL || !SERVICE_KEY) return [];
  const ac = new AbortController();
  const tm = setTimeout(() => ac.abort(), 12000);
  try {
    const res = await fetch(`${SUPABASE_URL}/rest/v1/${restPath}`, { headers: sbHeaders(), signal: ac.signal });
    const txt = await res.text();
    if (!res.ok) throw new Error(`Supabase REST ${res.status}: ${txt.slice(0, 160)}`);
    return txt ? JSON.parse(txt) : [];
  } finally {
    clearTimeout(tm);
  }
}

async function saveAgentReport(report) {
  if (!SUPABASE_URL || !SERVICE_KEY) return;
  try {
    const r = await fetch(`${SUPABASE_URL}/rest/v1/agent_reports`, {
      method: 'POST',
      headers: sbHeaders({ 'Content-Type': 'application/json', Prefer: 'return=minimal' }),
      body: JSON.stringify(report)
    });
    if (!r.ok) console.log('Aviso agent_reports:', r.status);
  } catch (e) {
    console.log('Aviso agent_reports:', e.message);
  }
}

async function sendTelegram(text) {
  if (!BOT_TOKEN || !CHAT_ID) {
    console.log(text);
    return;
  }
  const ac = new AbortController();
  const tm = setTimeout(() => ac.abort(), 10000);
  try {
    await fetch(`https://api.telegram.org/bot${BOT_TOKEN}/sendMessage`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ chat_id: CHAT_ID, text: String(text || '').slice(0, 4000), disable_web_page_preview: true }),
      signal: ac.signal
    });
  } catch (e) {
    console.log('Aviso Telegram:', e.message);
  } finally {
    clearTimeout(tm);
  }
}

// Mascara qualquer segredo, JWT, token ou credencial de URL antes de enviar para a IA
function sanitizeText(raw) {
  let s = String(raw || '');
  // JWTs
  s = s.replace(/eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}/g, '[JWT_MASKED]');
  // Chaves comuns (AIza..., ghp_..., sb_..., sk-...)
  s = s.replace(/\b(AIza[0-9A-Za-z_-]{20,}|gh[pousr]_[0-9A-Za-z]{20,}|sk-[0-9A-Za-z_-]{20,})\b/g, '[KEY_MASKED]');
  // Query params sensíveis
  s = s.replace(/([?&](?:password|pass|token|apikey|api_key|secret|key|username|user)=)[^&\s"'`]+/gi, '$1[MASKED]');
  // URLs com credenciais /live/user/pass/ ou /user/pass/12345
  s = s.replace(/(https?:\/\/[^/\s"'`]+\/(?:live|movie|series)\/)([^/\s"'`]+)\/([^/\s"'`]+)(\/)/gi, '$1[USER]/[PASS]$4');
  // Atribuições explícitas de senha/token em código
  s = s.replace(/((?:password|passwd|secret|token|service_role|api_key)\s*[:=]\s*['"`])[^'"`]{6,}(['"`])/gi, '$1[MASKED]$2');
  return s;
}

function getModelChain() {
  const base = MODE === 'ops'
    ? ['gemini-pro-latest', 'gemini-flash-latest', 'gemini-3.5-flash-lite']
    : ['gemini-flash-latest', 'gemini-3.5-flash-lite'];
  return GEMINI_MODEL ? [GEMINI_MODEL, ...base.filter(m => m !== GEMINI_MODEL)] : base;
}

async function askGeminiSingle(modelName, systemInstruction, userPrompt) {
  const url = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(modelName)}:generateContent?key=${encodeURIComponent(GEMINI_API_KEY)}`;
  const body = {
    system_instruction: { parts: [{ text: systemInstruction }] },
    contents: [{ role: 'user', parts: [{ text: userPrompt }] }],
    generationConfig: {
      temperature: 0.2,
      maxOutputTokens: 2500,
      responseMimeType: 'application/json',
      responseSchema: {
        type: 'OBJECT',
        properties: {
          status: { type: 'STRING', enum: ['ok', 'warn', 'error'] },
          summary: { type: 'STRING' },
          tips: {
            type: 'ARRAY',
            items: {
              type: 'OBJECT',
              properties: {
                priority: { type: 'STRING', enum: ['critico', 'melhoria', 'ideia'] },
                area: { type: 'STRING' },
                title: { type: 'STRING' },
                detail: { type: 'STRING' }
              },
              required: ['priority', 'area', 'title', 'detail']
            }
          }
        },
        required: ['status', 'summary', 'tips']
      }
    }
  };

  const ac = new AbortController();
  const tm = setTimeout(() => ac.abort(), 35000);
  try {
    const res = await fetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
      signal: ac.signal
    });
    const txt = await res.text();
    if (!res.ok) throw new Error(`Gemini API ${res.status}: ${txt.slice(0, 220)}`);
    const data = JSON.parse(txt);
    const parts = data?.candidates?.[0]?.content?.parts || [];
    const textPart = parts.find(p => p && typeof p.text === 'string' && !p.thought) || parts[0];
    const outText = String(textPart?.text || '').trim().replace(/^```json\s*/i, '').replace(/```\s*$/, '').trim();
    if (!outText) throw new Error('Resposta vazia da Gemini API.');
    const parsed = JSON.parse(outText);
    const status = ['ok', 'warn', 'error'].includes(parsed.status) ? parsed.status : 'ok';
    const summary = String(parsed.summary || 'Análise concluída.').slice(0, 240);
    const tips = (Array.isArray(parsed.tips) ? parsed.tips : []).slice(0, 5).map(t => ({
      kind: 'ai_tip',
      priority: ['critico', 'melhoria', 'ideia'].includes(t.priority) ? t.priority : 'ideia',
      area: String(t.area || 'Geral').slice(0, 30),
      title: String(t.title || 'Observação').slice(0, 90),
      detail: String(t.detail || '').slice(0, 260)
    }));
    console.log('Modelo IA utilizado:', modelName);
    return { status, summary, tips };
  } finally {
    clearTimeout(tm);
  }
}

async function askGeminiJson(systemInstruction, userPrompt) {
  if (!GEMINI_API_KEY) {
    throw new Error('GEMINI_API_KEY não configurada nos Secrets do GitHub.');
  }
  const chain = getModelChain();
  let lastErr = null;
  for (const modelName of chain) {
    try {
      return await askGeminiSingle(modelName, systemInstruction, userPrompt);
    } catch (e) {
      lastErr = e;
      console.log(`Fallback IA (${modelName} falhou):`, String(e && e.message ? e.message : e).slice(0, 140));
    }
  }
  throw lastErr || new Error('Todos os modelos IA falharam.');
}

function formatTelegramReport(title, result) {
  const icon = result.status === 'error' ? '🔴' : (result.status === 'warn' ? '🟡' : '✅');
  const lines = [
    `${icon} ${title}`,
    result.summary
  ];
  if (result.tips.length) {
    lines.push('');
    for (const t of result.tips) {
      const pIcon = t.priority === 'critico' ? '🔴' : (t.priority === 'melhoria' ? '🟡' : '💡');
      lines.push(`${pIcon} [${t.area}] ${t.title}`);
      lines.push(`   ${t.detail}`);
    }
  }
  return lines.join('\n');
}

async function runOpsMode() {
  const [pkgs, users, reports] = await Promise.all([
    sbRest('packages?select=id,name,version,catalog_size,updated_at'),
    sbRest('app_users?select=id,active,expires_at,last_seen,package_id,max_devices'),
    sbRest('agent_reports?select=agent,status,summary,items,created_at&order=created_at.desc&limit=15')
  ]);

  const now = Date.now();
  const DAY = 86400000;
  const usersByPkg = new Map();
  for (const u of users) {
    if (!u.package_id) continue;
    usersByPkg.set(u.package_id, (usersByPkg.get(u.package_id) || 0) + 1);
  }

  let totalStorageBytes = 0;
  let idlePkgs14d = 0;
  let availablePkgs = 0;
  for (const p of pkgs) {
    totalStorageBytes += Number(p.catalog_size || 0);
    const cnt = usersByPkg.get(p.id) || 0;
    if (cnt === 0) {
      availablePkgs++;
      const upd = p.updated_at ? Date.parse(p.updated_at) : 0;
      if (upd && (now - upd) > 14 * DAY) idlePkgs14d++;
    }
  }

  let activeUsers = 0, expiredUsers = 0, expSoon7d = 0, online24h = 0, locked1Device = 0;
  for (const u of users) {
    const expTs = u.expires_at ? Date.parse(u.expires_at) : null;
    const isExp = expTs && expTs < now;
    if (u.active && !isExp) activeUsers++;
    if (isExp) expiredUsers++;
    if (u.active && expTs && expTs >= now && (expTs - now) <= 7 * DAY) expSoon7d++;
    if (u.last_seen && (now - Date.parse(u.last_seen)) <= DAY) online24h++;
    if (Number(u.max_devices) === 1) locked1Device++;
  }

  const recentAgents = reports
    .filter(r => r.agent !== 'consultor_ia_ops' && r.agent !== 'consultor_ia_code')
    .slice(0, 8)
    .map(r => ({
      agent: r.agent,
      status: r.status,
      summary: sanitizeText(r.summary || '').slice(0, 180),
      err_count: Array.isArray(r.items) ? r.items.filter(i => i.kind === 'pkg_err').length : 0,
      warn_count: Array.isArray(r.items) ? r.items.filter(i => i.kind === 'pkg_warn' || i.kind === 'user_exp').length : 0,
      created_at: r.created_at
    }));

  const snapshot = {
    data_ref: new Date().toISOString().slice(0, 10),
    listas: {
      total: pkgs.length,
      disponiveis_sem_cliente: availablePkgs,
      paradas_mais_14_dias: idlePkgs14d,
      storage_catalogos_mb: Number((totalStorageBytes / (1024 * 1024)).toFixed(1))
    },
    clientes: {
      total: users.length,
      ativos: activeUsers,
      vencidos: expiredUsers,
      vencem_em_7_dias: expSoon7d,
      ativos_ultimas_24h: online24h,
      travados_em_1_tela: locked1Device
    },
    ultimos_relatorios_agentes: recentAgents
  };

  const sysPrompt = [
    'Você é o Consultor IA de Operação do ecossistema SURUBIM (streaming R$ 0 em Vercel Hobby + Supabase Free).',
    'Analise APENAS os números reais fornecidos no JSON. NUNCA invente números, servidores ou problemas sem evidência.',
    'NUNCA use a sigla de TV por IP proibida (use "streaming", "listas" ou "canais").',
    'Responda em português do Brasil, direto, prático e acionável (máx 4 dicas).',
    'Se a operação estiver saudável e sem gargalos relevantes, use status "ok" e no máximo 1-2 dicas leves de otimização.'
  ].join(' ');

  const result = await askGeminiJson(sysPrompt, `Raio-X operacional de hoje:\n${JSON.stringify(snapshot, null, 2)}`);
  const title = '🧠 Consultor IA · Operação';

  await saveAgentReport({
    agent: 'consultor_ia_ops',
    title,
    status: result.status,
    source: IS_MANUAL ? 'Manual' : 'GitHub Actions',
    summary: result.summary,
    items: result.tips
  });

  if (IS_MANUAL || result.status !== 'ok' || result.tips.length > 0) {
    await sendTelegram(formatTelegramReport(title, result));
  }
  console.log('Consultor IA (Operação) concluído:', result.status, '-', result.tips.length, 'dica(s).');
}

function runDeterministicCodeChecks() {
  const findings = [];
  // 1. Limite Vercel Hobby 12 funções em api/
  if (fs.existsSync('api') && fs.statSync('api').isDirectory()) {
    const fnFiles = fs.readdirSync('api').filter(f => /\.(js|mjs|cjs|ts)$/i.test(f) && !f.startsWith('_'));
    if (fnFiles.length > 12) {
      findings.push(`CRÍTICO: Pasta api/ tem ${fnFiles.length} funções (limite Vercel Hobby é 12).`);
    }
  }
  // 2. Paridade painel web vs APK Android
  const pWeb = 'painel/index.html';
  const pApk = 'app/src/painel/assets/index.html';
  if (fs.existsSync(pWeb) && fs.existsSync(pApk)) {
    const a = fs.readFileSync(pWeb);
    const b = fs.readFileSync(pApk);
    if (!a.equals(b)) {
      findings.push('CRÍTICO: painel/index.html e app/src/painel/assets/index.html estão dessincronizados (o APK será compilado com versão antiga).');
    }
  }
  return findings;
}

function getCleanGitDiff() {
  try {
    const diff = execSync(
      'git diff HEAD~1..HEAD -- . ":(exclude)*.png" ":(exclude)*.jpg" ":(exclude)*.jpeg" ":(exclude)*.webp" ":(exclude)*.apk" ":(exclude)*.zip" ":(exclude)package-lock.json"',
      { encoding: 'utf8', maxBuffer: 4 * 1024 * 1024 }
    );
    return diff;
  } catch (_) {
    try {
      return execSync('git show --stat HEAD', { encoding: 'utf8', maxBuffer: 1024 * 1024 });
    } catch (__) {
      return '';
    }
  }
}

async function runCodeMode() {
  const detFindings = runDeterministicCodeChecks();
  let commitMsg = '';
  try { commitMsg = execSync('git log -1 --pretty=%s', { encoding: 'utf8' }).trim(); } catch (_) {}
  const rawDiff = getCleanGitDiff();
  const cleanDiff = sanitizeText(rawDiff).slice(0, 22000);

  if (!cleanDiff.trim() && !detFindings.length) {
    console.log('Sem diff relevante para auditar.');
    return;
  }

  const sysPrompt = [
    'Você é o Auditor IA de Código do ecossistema SURUBIM (orçamento R$ 0, Vercel Hobby 12 funções, Supabase Free, Android/TVs 1 GB RAM).',
    'Analise o diff do último commit e os achados determinísticos.',
    'REGRAS RÍGIDAS:',
    '1. Só reporte bugs reais, pontas soltas, falhas de segurança/edge cases ou riscos concretos com evidência direta no diff.',
    '2. Se o código estiver limpo e sem pontas soltas reais, retorne status "ok", summary positivo curto e tips vazia [].',
    '3. NUNCA invente problemas genéricos ou sugestões cosméticas.',
    '4. NUNCA use a sigla proibida de TV por IP.',
    '5. Máximo de 4 dicas objetivas em português do Brasil.'
  ].join(' ');

  const userPrompt = [
    `Repositório: ${REPO_NAME}${BRANCH_NAME ? ' (branch ' + BRANCH_NAME + ')' : ''}`,
    repoFocusHint(REPO_NAME),
    `Último commit: ${sanitizeText(commitMsg)}`,
    detFindings.length ? `Achados determinísticos:\n- ${detFindings.join('\n- ')}` : 'Achados determinísticos: nenhum.',
    `\nDiff sanitizado (truncado em 22 KB):\n${cleanDiff}`
  ].join('\n');

  const result = await askGeminiJson(sysPrompt, userPrompt);

  // Garante que achado determinístico crítico nunca seja suavizado pela IA
  if (detFindings.length && result.status === 'ok') {
    result.status = 'error';
    result.tips.unshift({
      kind: 'ai_tip',
      priority: 'critico',
      area: 'Integridade',
      title: 'Falha estrutural detectada no repositório',
      detail: detFindings.join(' ').slice(0, 250)
    });
  }

  const title = `🧠 Consultor IA · Código (${REPO_NAME}${BRANCH_NAME && BRANCH_NAME !== 'main' ? ':' + BRANCH_NAME : ''})`;

  await saveAgentReport({
    agent: 'consultor_ia_code',
    title,
    status: result.status,
    source: IS_MANUAL ? 'Manual' : `Push · ${REPO_NAME}`,
    summary: result.summary,
    items: result.tips
  });

  if (IS_MANUAL || result.status !== 'ok') {
    await sendTelegram(formatTelegramReport(title, result));
  }
  console.log(`Consultor IA (Código ${REPO_NAME}) concluído:`, result.status, '-', result.tips.length, 'achado(s).');
}

(async () => {
  try {
    if (MODE === 'code') await runCodeMode();
    else await runOpsMode();
  } catch (e) {
    console.error('Erro Consultor IA:', e && e.message ? e.message : e);
    if (IS_MANUAL) {
      await sendTelegram(`⚠️ Consultor IA (${MODE}) falhou: ${String(e.message || e).slice(0, 200)}`);
    }
    process.exit(1);
  }
})();
