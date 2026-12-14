const fs = require('fs');
const path = require('path');

const errors = [];
function walk(dir) {
  if (!fs.existsSync(dir)) return;
  for (const ent of fs.readdirSync(dir, { withFileTypes: true })) {
    if (ent.name === '.git' || ent.name === 'build' || ent.name === '.gradle') continue;
    const p = path.join(dir, ent.name);
    if (ent.isDirectory()) walk(p);
    else if (ent.name.endsWith('.java')) {
      const s = fs.readFileSync(p, 'utf8');
      if (/\biptv\b/i.test(s)) errors.push(`Termo proibido em ${p}`);
      let c = 0, pa = 0;
      let inStr = false, inChar = false, inLc = false, inBc = false;
      for (let i = 0; i < s.length; i++) {
        const ch = s[i], nx = s[i+1] || '';
        if (inLc) { if (ch === '\n') inLc = false; continue; }
        if (inBc) { if (ch === '*' && nx === '/') { inBc = false; i++; } continue; }
        if (inStr) { if (ch === '\\') i++; else if (ch === '"') inStr = false; continue; }
        if (inChar) { if (ch === '\\') i++; else if (ch === "'") inChar = false; continue; }
        if (ch === '/' && nx === '/') { inLc = true; i++; continue; }
        if (ch === '/' && nx === '*') { inBc = true; i++; continue; }
        if (ch === '"') { inStr = true; continue; }
        if (ch === "'") { inChar = true; continue; }
        if (ch === '{') c++; else if (ch === '}') c--;
        if (ch === '(') pa++; else if (ch === ')') pa--;
      }
      if (c !== 0 || pa !== 0) errors.push(`Delimitadores desbalanceados em ${p} (chaves=${c}, paren=${pa})`);
    }
  }
}
walk('app/src');
if (errors.length) {
  console.error(errors.join('\n'));
  process.exit(1);
}
console.log('Pre-flight Android aprovado com 0 erros.');
