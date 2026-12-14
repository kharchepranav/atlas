'use strict';

const $ = selector => document.querySelector(selector);
const all = selector => document.querySelectorAll(selector);
const icons = {
  search: '<circle cx="10.7" cy="10.7" r="7.2"/><path d="m16 16 5 5"/>',
  chart: '<path d="M4 20v-8m7 8V4m7 16V9"/>',
  code: '<path d="m7 7-5 5 5 5m10-10 5 5-5 5M14 4l-4 16"/>',
  close: '<path d="m6 6 12 12M6 18 18 6"/>',
  arrow: '<path d="M4 12h15m-6-6 6 6-6 6"/>',
  right: '<path d="m9 6 6 6-6 6"/>',
  layers: '<path d="m2 7 10-5 10 5-10 5zM2 12l10 5 10-5M2 17l10 5 10-5"/>',
  type: '<path d="M4 8V5h16v3M12 5v14m-4 0h8"/>',
  sparkle: '<path d="m10 4 2.1 6.8L19 13l-6.9 2.2L10 22l-2.2-6.8L1 13l6.8-2.2zM19 2v6m-3-3h6"/>',
  flow: '<circle cx="5" cy="5" r="2.5"/><circle cx="19" cy="19" r="2.5"/><path d="M5 8v5a6 6 0 0 0 6 6h5m3-14h-2C8 5 16 19 6 19H3m13-17 3 3-3 3"/>',
  info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v5m0-9v.5"/>',
  book: '<path d="M12 6Q7 3 2 5v14q5-2 10 1 5-3 10-1V5q-5-2-10 1v14"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 6v6l4 2"/>',
  network: '<rect x="9" y="2" width="6" height="6" rx="1"/><rect x="2" y="16" width="6" height="6" rx="1"/><rect x="16" y="16" width="6" height="6" rx="1"/><path d="M5 16v-4h14v4M12 8v4"/>',
  message: '<path d="M6 17H3V4h18v13H11l-5 4zM7 9h10m-10 4h6"/>',
  database: '<ellipse cx="12" cy="5" rx="8" ry="3"/><path d="M4 5v14a8 3 0 0 0 16 0V5m0 7a8 3 0 0 1-16 0"/>',
  pulse: '<path d="M2 12h5l3-9 4 18 3-9h5"/>',
  bolt: '<path d="M13 2 4 14h7l-1 8 10-12h-7z"/>'
};
const icon = name => `<svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round">${icons[name]}</svg>`;
all('[data-icon]').forEach(node => node.outerHTML = icon(node.dataset.icon));

const escapeHtml = value => String(value).replace(/[&<>"']/g, ch => ({
  '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
})[ch]);
const query = $('#query');
const defaultQuery = 'How do I avoid charging customers twice?';
let results, selected, pending, mode = 'hybrid';

function topic(hit) {
  const glyph = { 'Distributed systems':'network', Databases:'database', Reliability:'pulse',
      Messaging:'message', Search:'search', Performance:'bolt' }[hit.topic] || 'book';
  return `<span class="topic" data-topic="${escapeHtml(hit.topic)}">${icon(glyph)}${escapeHtml(hit.topic)}</span>`;
}

function setStatus(text, ready) {
  $('#status').classList.toggle('ready', ready);
  $('#status').textContent = text;
}

async function search(text) {
  query.value = text;
  sizeQuery();
  query.setCustomValidity('');
  $('#clear').hidden = !text;
  if (pending) pending.abort();
  const request = pending = new AbortController();
  $('#message').textContent = 'Searching…';
  $('#submit').disabled = true;
  try {
    const response = await fetch('api/search?' + new URLSearchParams({q:text}), {signal:request.signal});
    const data = await response.json();
    if (!response.ok) throw new Error(data.detail || 'Please try another search.');
    results = data;
    selected = null;
    setStatus('Model online', true);
    $('#time').innerHTML = icon('clock') + (data.elapsedMs < .1 ? '&lt;0.1' : data.elapsedMs.toFixed(1)) + ' ms';
    $('#count').textContent = data.corpusSize.toLocaleString() + ' notes';
    $('#model').textContent = data.model;
    render();
  } catch (error) {
    if (request.signal.aborted) return;
    if (!results) setStatus('Unavailable', false);
    $('#hits').replaceChildren();
    $('#time').replaceChildren();
    $('#inspector').hidden = true;
    results = null;
    $('#message').textContent = error instanceof TypeError ? 'Cannot reach Atlas. Try searching again.' : error.message;
  } finally {
    if (request === pending) $('#submit').disabled = false;
  }
}

function render() {
  all('[data-mode]').forEach(b => b.setAttribute('aria-pressed', b.dataset.mode === mode));
  if (!results) return;
  const top = results.hits.filter(hit => hit[mode] && hit[mode] <= results.limit).sort((a,b) => a[mode] - b[mode]);
  $('#message').textContent = top.length ? '' : 'No keyword matches. Try Hybrid or Semantic search.';
  $('#inspector').hidden = !top.length;
  const list = $('#hits');
  list.replaceChildren();
  for (const hit of top) {
    const item = document.createElement('li');
    item.innerHTML = `<button class="hit" aria-pressed="false">
      <span class="number">${hit[mode]}</span>
      <span><span class="title">${escapeHtml(hit.title)}</span>
      <span class="excerpt">${escapeHtml(hit.text)}</span>${topic(hit)}</span>${icon('right')}
    </button>`;
    item.firstChild.onclick = () => {
      const open = selected === hit || matchMedia('(max-width: 880px)').matches;
      select(hit);
      if (open) readNote();
    };
    list.append(item);
  }
  if (top.length) select(top.includes(selected) ? selected : top[0]);
}

function select(hit) {
  selected = hit;
  all('.hit').forEach((button, i) => button.setAttribute('aria-pressed', i + 1 === hit[mode]));
  $('#breakdown').innerHTML = `<h3>${escapeHtml(hit.title)}</h3>${explanation(hit)}
    <button class="read" id="read">Read full note ${icon('arrow')}</button>`;
  $('#read').onclick = readNote;
}

function explanation(hit, scope = "inspector") {
  const source = (key, symbol, label) => {
    const rank = hit[key];
    const value = rank ? 1 / (results.rrfK + rank) : 0;
    return `<div class="row"><span class="rank-key">${icon(symbol)}${label}
        <b>${rank ? '#' + rank : 'Unranked'}</b></span><span class="value">+${value.toFixed(4)}</span></div>`;
  };
  return `${flow(hit, scope)}
    ${source('bm25','type','Keyword')}
    ${source('semantic','sparkle','Semantic')}
    <div class="score"><span>Hybrid score</span><strong>${hit.fusionScore.toFixed(4)}</strong></div>`;
}

// Plot the first five ranks. If selected outside that window, add its exact rank below the column.
function flow(hit, scope) {
  const keys = ['bm25','semantic','hybrid'];
  const names = ['Keyword', 'Semantic', 'Hybrid'];
  const x = i => 40 + i * 128, y = rank => 43 + (rank - 1) * 31;
  const row = (doc,key) => doc[key] && doc[key] <= 5 ? doc[key] : doc === hit ? 6 : null;
  const paths = [], nodes = [];
  // Let a line that leaves the top five fade out at the chart edge.
  for (const doc of results.hits) {
    if (doc === hit) continue;
    for (let i = 0; i < 2; i++) {
      const a = doc[keys[i]], b = doc[keys[i+1]];
      if (!a || !b || (a <= 5) === (b <= 5)) continue;
      const start = a <= 5 ? i : i+1;
      const offset = a <= 5 ? 1 : -1;
      const depth = Math.min(12, Math.max(a,b));
      const from = y(Math.min(a,b));
      paths.push(`<path transform="translate(${x(start)},0) scale(${offset},1)" d="M0 ${from} C64 ${from} 64 ${y(depth)} 128 ${y(depth)}" fill="none" stroke="url(#leaving-${scope})" stroke-width="1.8"/>`);
    }
  }
  for (const doc of results.hits.filter(h => h !== hit).concat(hit)) {
    const active = doc === hit;
    for (let i = 0; i < 3; i++) {
      const key = keys[i], r = row(doc,key);
      if (!r) continue;
      const next = row(doc,keys[i+1]);
      if (i < 2 && next && doc[key] && doc[keys[i+1]]) {
        const d = `M${x(i)} ${y(r)} C${x(i)+64} ${y(r)} ${x(i)+64} ${y(next)} ${x(i+1)} ${y(next)}`;
        paths.push(`<path d="${d}" fill="none" stroke="${active?'#4263ee':'#dce3f1'}" stroke-width="${active?3:1.8}"/>`);
      }
      nodes.push(`<g transform="translate(${x(i)},${y(r)})"><title>${escapeHtml(doc.title)}</title>
        <circle r="${active ? 12 : 10}" fill="${active ? '#3758e9' : '#f1f4fa'}"/>
        <text class="node${active?' active':''}" y="4">${doc[key] || '–'}</text></g>`);
    }
  }
  return `<svg class="graph" viewBox="0 0 336 ${keys.some(k=>row(hit,k)===6) ? 214 : 184}" role="img"
      aria-label="Keyword rank ${hit.bm25 || 'missing'}, semantic rank ${hit.semantic || 'missing'}, hybrid rank ${hit.hybrid}">
      <defs><linearGradient id="leaving-${scope}" gradientUnits="userSpaceOnUse" x1="0" x2="0" y1="136" y2="184">
        <stop stop-color="#dce3f1"/><stop offset="1" stop-color="#dce3f1" stop-opacity="0"/>
      </linearGradient></defs>
      ${names.map((name,i) => `<text x="${x(i)}" y="13">${name}</text>`).join('')}
      ${paths.join('')}${nodes.join('')}</svg>`;
}

function modal(content) {
  $('#dialogContent').innerHTML = content;
  $('#dialog').showModal();
}
function readNote() {
  modal(`${topic(selected)}<h2 id="dialogTitle">${escapeHtml(selected.title)}</h2>
    <p>${escapeHtml(selected.text)}</p><div class="mobile-chart">${explanation(selected, "reader")}</div>`);
}
$('#dismiss').onclick = () => $('#dialog').close();
$('#dialog').onclick = e => {
  if (e.target === $('#dialog')) {
    const box = e.target.getBoundingClientRect();
    if (e.clientX < box.left || e.clientX > box.right || e.clientY < box.top || e.clientY > box.bottom) e.target.close();
  }
};
$('#help').onclick = () => modal(`<h2 id="dialogTitle">How ranking works</h2>
  <p><b>Keyword</b> uses Lucene BM25 to reward matching terms, especially rare ones. <b>Semantic</b> uses a local BGE model to find notes with similar meaning.</p>
  <p><b>Hybrid</b> combines the two lists with reciprocal rank fusion. A note earns 1 / (${results.rrfK} + rank) from each list it appears in. Higher totals rank first. A missing rank contributes zero.</p>
  <p>The blue line tracks your selected note. Gray lines connect other notes in the top five. The score measures rank agreement.</p>`);
$('#api').onclick = () => {
  const url = 'api/search?' + new URLSearchParams({q:results?.query || defaultQuery,limit:5});
  modal(`<h2 id="dialogTitle">Search API</h2>
    <p>Query all three methods with one request.</p>
    <pre>GET /api/search?q=cache&amp;limit=5</pre>
    <p><b>q</b> is required and accepts up to 256 characters. <b>limit</b> controls results per method, from 1 to 20. The default is 10.</p>
    <p>The response includes every note in at least one top list. Sort by <b>bm25</b>, <b>semantic</b> or <b>hybrid</b> rank and keep ranks 1 through the limit. Missing ranks are null.</p>
    <p><a href="${escapeHtml(url)}" rel="noopener" target="_blank">Open current query as JSON ↗</a></p>`);
};

$('#searchForm').onsubmit = event => {
  event.preventDefault();
  if (!/[\p{Letter}\p{Number}]/u.test(query.value)) {
    query.setCustomValidity('Enter a word or number.');
    query.reportValidity();
  } else search(query.value);
};
function sizeQuery() {
  if (!query.clientWidth) return;
  query.style.height = 'auto';
  query.style.height = Math.min(120, query.scrollHeight) + 'px';
}
query.onkeydown = event => {
  if (event.key === 'Enter' && !event.isComposing) {
    event.preventDefault();
    $('#searchForm').requestSubmit();
  }
};
query.oninput = () => {
  sizeQuery();
  $('#clear').hidden = !query.value;
  query.setCustomValidity('');
};
$('#clear').onclick = () => {
  query.value = '';
  query.oninput();
  query.focus();
};
all('[data-query]').forEach(b => b.onclick = () => search(b.dataset.query));
all('[data-mode]').forEach(b => b.onclick = () => {
  mode = b.dataset.mode;
  selected = null;
  render();
});


// A small, resolution-independent wireframe landscape for the search header.
function terrain() {
  const canvas = $('#terrain');
  const w = canvas.clientWidth, h = canvas.clientHeight;
  if (!w || !h) return;
  const dpr = Math.min(2, window.devicePixelRatio || 1);
  canvas.width = w*dpr;
  canvas.height = h*dpr;
  const ctx = canvas.getContext('2d');
  const scale = Math.max(.69, w/1450);
  ctx.setTransform(dpr*scale,0,0,dpr*h/265,dpr*w,0);
  const gradient = ctx.createLinearGradient(-890,0,0,0);
  gradient.addColorStop(0, '#628afd00');
  gradient.addColorStop(.33, '#88aaff4d');
  gradient.addColorStop(.68, '#5169f7b8');
  gradient.addColorStop(1, '#4662fa66');
  const bump = (x,y) => Math.exp(-x*x-y*y);
  function point(u,v) {
    const x = u + 124*v + 16*Math.cos(8*v+u/97);
    const ridge = 155*bump((u+310)/136, (v-.37)/.37)
      + 72*bump((u+570)/150, (v-.65)/.32)
      + 96*bump((u+45)/106, (v-.63)/.36);
    const y = 119 + v*206 + 22*Math.sin(x/75 - v*4) - ridge;
    return [x, y];
  }
  ctx.strokeStyle = gradient;
  ctx.lineWidth = .78;
  for (let j=0; j<=56; j++) {
    ctx.beginPath();
    for (let u=-1020; u<=30; u+=5) ctx.lineTo(...point(u,j/56));
    ctx.stroke();
  }
  ctx.lineWidth = .54;
  for (let i=-102; i<=3; i++) {
    ctx.beginPath();
    for (let j=0; j<=56; j++) ctx.lineTo(...point(i*10,j/56));
    ctx.stroke();
  }
  for (const [u,j] of [[-530,35],[-390,23],[-310,16],[-220,29],[-300,41],[-130,33]]) {
    const [x,y] = point(u,j/56);
    for (const [r,color] of [[13,'#5375ff29'],[7,'#8ba1ff99'],[4.8,'#fff'],[3.1,'#365efa']]) {
      ctx.fillStyle = color;
      ctx.beginPath();
      ctx.arc(x,y,r,0,2*Math.PI);
      ctx.fill();
    }
  }
}

// Independently compare the two ranked lists in each saved test case.
function compareQueries(data) {
  const dcg = gains => gains.slice(0, data.cutoff).reduce((s,v,i) => s + v/Math.log2(i+2), 0);
  let wins = 0, losses = 0;
  for (const q of data.queries) {
    // The ideal denominator is identical within each pair, so compare DCG directly.
    const gain = id => q.relevance[id] || 0;
    const delta = dcg(q.hybrid.map(gain)) - dcg(q.bm25.map(gain));
    if (delta > 0) wins++;
    if (delta < 0) losses++;
  }
  const lift = (data.metrics.hybrid.ndcgAt10 / data.metrics.bm25.ndcgAt10 - 1) * 100;
  return `<section class="comparison"><strong>${lift >= 0 ? '+' : ''}${lift.toFixed(1)}%</strong>
    <div><h3>Hybrid vs. keyword search on nDCG@10</h3>
    <p>Hybrid ranked better on ${wins} queries, tied on ${data.queryCount-wins-losses} and ranked worse on ${losses}.</p></div>
    </section>`;
}

async function benchmark() {
  const report = $('#report');
  if (report.dataset.ready) return;
  report.textContent = 'Loading benchmark…';
  try {
    const response = await fetch('scifact.json');
    if (!response.ok) throw new Error('Report unavailable');
    const data = await response.json();
    const methods = {bm25:'Keyword', semantic:'Semantic', hybrid:'Hybrid'};
    const metrics = [
      ['ndcgAt10', 'nDCG@10', 'Rewards relevant papers appearing higher in the first ten results.'],
      ['recallAt10', 'Recall@10', 'Share of judged relevant papers found in the top ten, averaged across queries.'],
      ['mrrAt10', 'MRR@10', 'Mean reciprocal rank of the first relevant paper. A miss earns zero.']
    ];
    const charts = metrics.map(([key,label,description]) => {
      const rows = Object.entries(methods).map(([id,method]) => {
        const value = data.metrics[id][key];
        return `<div class="barline"><span>${method}</span>
          <div><b class="${id}" style="width:${100*value}%"></b></div><strong>${value.toFixed(4)}</strong></div>`;
      }).join('');
      return `<article class="metric"><h2>${label}</h2>${rows}<p>${description}</p></article>`;
    }).join('');
    report.innerHTML = `<div class="bench-heading"><h2>BEIR · SciFact</h2>
      <span>${data.corpusSize.toLocaleString()} documents · ${data.queryCount} test queries</span></div>
      <div class="metrics">${charts}</div>
      ${compareQueries(data)}
      <section class="panel method"><h2>About this evaluation</h2>
      <p>This is an offline run on scientific abstracts, separate from the engineering notes in Search. Each query uses the same corpus and relevance judgments across all three methods. Larger scores are better.</p>
      <p>Lucene BM25 ranks keyword matches. BGE-small-en-v1.5 ranks dense vectors. Hybrid combines the top 50 from each list with reciprocal rank fusion (k = 10). The JSON report includes per-query ranks and relevance labels.</p>
      <a class="read" href="scifact.json" download>Download results (.json) ${icon('arrow')}</a></section>`;
    report.dataset.ready = 'true';
  } catch {
    report.textContent = 'Could not load the SciFact report. Try reloading this page.';
  }
}

function route() {
  const showBench = location.hash === '#benchmark';
  $('#bench').hidden = !showBench;
  $('#explore').hidden = showBench;
  all('nav a').forEach(a => {
    if ((a.hash === '#benchmark') === showBench) a.setAttribute('aria-current', 'page');
    else a.removeAttribute('aria-current');
  });
  if (showBench) benchmark();
  else { terrain(); sizeQuery(); }
  window.scrollTo(0,0);
}
window.addEventListener('resize', () => { terrain(); sizeQuery(); });
document.fonts.ready.then(sizeQuery);
window.addEventListener('hashchange', route);
route();
search(defaultQuery);
