const one = selector => document.querySelector(selector);
const slides = [...document.querySelectorAll('.front img')];
const names = ['Speed Dial', 'Playlists', 'Albums', 'Artists'];
let index = 0;

function change(delta) {
  index = (index + delta + slides.length) % slides.length;
  slides.forEach((img, i) => img.hidden = i !== index);
  one('.switch small').textContent = '0' + (index + 1) + ' / 04';
  one('.switch strong').textContent = names[index];
  one('.rear img').src = slides[(index + 1) % slides.length].src;
  if (!matchMedia('(prefers-reduced-motion: reduce)').matches) {
    one('.front .glass').animate([{opacity:0.5},{opacity:1}],{duration:230});
  }
}
one('.next').onclick = () => change(1);
one('.prev').onclick = () => change(-1);
one('.showcase').onkeydown = e => {
  if (e.key === 'ArrowRight' || e.key === 'ArrowLeft') {
    e.preventDefault();
    change(e.key === 'ArrowRight' ? 1 : -1);
  }
};
let start;
one('.art').ontouchstart = e => start = e.touches[0];
one('.art').ontouchend = e => {
  if (!start) return;
  const t = e.changedTouches[0], dx = t.clientX - start.clientX;
  if (Math.abs(dx) > Math.max(45, Math.abs(t.clientY - start.clientY))) change(dx < 0 ? 1 : -1);
  start = null;
};
const toggle = one('.toggle');
function menu(open) {
  toggle.setAttribute('aria-expanded', String(open));
  one('nav').classList.toggle('open', open);
}
toggle.onclick = () => menu(toggle.getAttribute('aria-expanded') !== 'true');
document.addEventListener('click', e => {if (!toggle.contains(e.target)) menu(false)});
document.addEventListener('keydown', e => {
  if (e.key === 'Escape' && one('nav').classList.contains('open')) {menu(false); toggle.focus()}
});
const dialog = one('dialog');
const repo = 'https://github.com/shteeeb/Dial';
const builds = [
  ['arm64-v8a','ARM64','Most modern phones and tablets'],
  ['universal','Universal','Choose this if you are unsure'],
  ['armeabi-v7a','ARM 32-bit','Older 32-bit Android devices'],
  ['x86_64','x86-64','Intel and AMD Android devices']
];
function populate(version, assets) {
  const rows = builds.map(([id, name, hint]) => {
    const link = document.createElement('a');
    link.innerHTML = '<span><strong>' + name + '</strong><small>' + hint + '</small></span><svg><use href="#down"/></svg>';
    if (!assets) link.href = repo + '/releases/download/' + version + '/Dial-' + version + '-' + id + '.apk';
    else {
      const match = assets.find(a => a.name.toLowerCase().endsWith('-' + id + '.apk') &&
        a.browser_download_url.startsWith(repo + '/releases/download/'));
      if (!match) return null;
      link.href = match.browser_download_url;
    }
    return link;
  }).filter(Boolean);
  if (rows.length) {
    one('#builds').replaceChildren(...rows);
    document.querySelectorAll('[data-version]').forEach(el => el.textContent = version);
  }
}
populate('v2.0.5');
document.querySelectorAll('[data-download]').forEach(link => {
  link.onclick = e => {
    if (!dialog.showModal || e.ctrlKey || e.metaKey || e.shiftKey || e.altKey) return;
    e.preventDefault();
    dialog.showModal();
  };
});
dialog.onclick = e => {
  const b = dialog.getBoundingClientRect();
  if (e.target === dialog && (e.clientX < b.left || e.clientX > b.right || e.clientY < b.top || e.clientY > b.bottom)) dialog.close();
};
fetch('https://api.github.com/repos/shteeeb/Dial/releases/latest')
  .then(r => r.ok ? r.json() : null)
  .then(data => {
    if (data && Array.isArray(data.assets) && data.tag_name) populate(data.tag_name, data.assets);
  }).catch(() => {});

// Render the background separately so the app previews stay still.
const field = one('.atmosphere');
const matrix = one('#matrix');
const ctx = matrix.getContext('2d');
const motion = one('.motion');
const reduce = matchMedia('(prefers-reduced-motion: reduce)');
let paused = reduce.matches, inView = true, elapsed = 0, lastTime = 0, frame = 0;
let cells = [], tile, halo, width, height, pitch;
let pointer = null;
function clearPointer() { pointer = null; }
document.addEventListener('pointermove', e => {
  if (e.pointerType === 'touch' || dialog.open || !inView) return clearPointer();
  pointer = { x: e.clientX, y: e.clientY };
}, { passive: true });
document.documentElement.addEventListener('pointerleave', clearPointer);
window.addEventListener('blur', clearPointer);

function layoutMatrix() {
  width = field.clientWidth;
  height = field.clientHeight;
  const scale = Math.min(1.5, window.devicePixelRatio || 1);
  matrix.width = Math.round(width * scale);
  matrix.height = Math.round(height * scale);
  ctx.setTransform(scale, 0, 0, scale, 0, 0);
  pitch = Math.max(24, Math.min(50, Math.round(width / 34)));
  const size = Math.round(pitch * 44 / 54);
  tile = new Path2D();
  tile.roundRect(-size/2, -size/2, size, size, size * .18);
  halo = ctx.createRadialGradient(0,0,0,0,0,pitch*1.32);
  halo.addColorStop(0,'#ff1e4eab');
  halo.addColorStop(1,'#fa103800');
  cells = [];
  for(let y = 0; y <= height + pitch; y += pitch) {
    for(let x = Math.round((width % pitch)/2); x <= width + pitch; x += pitch) {
      const rx = x / width, ry = y / height;
      const centerFade = width < 761 ? .07 + .93 * Math.min(1, Math.abs(rx - .5)**5*32 + Math.max(0, ry - .42)*4 + Math.max(0,.22-ry)*4)
        : .065 + .935 * Math.min(1, Math.pow(Math.abs(rx - .235)*3.4,4) + Math.pow(Math.abs(ry - .5)*1.95,4));
      cells.push({x,y, light:0, strength:centerFade * (.15 + .85 * Math.random()**2),
        offset: Math.random()*6.28, speed:.28 + Math.random()*.6, glow:Math.random()<.32});
    }
  }
  drawMatrix();
}
function drawMatrix() {
  ctx.clearRect(0,0,width,height);
  const time = elapsed/1000;
  const bounds = pointer && !dialog.open ? matrix.getBoundingClientRect() : null;
  const x = bounds && pointer.x - bounds.left, y = bounds && pointer.y - bounds.top;
  for (const cell of cells) {
    const pulse = (.5 + .5*Math.cos(time*cell.speed + cell.offset)) ** 5;
    // Brighten the nearest square and let its neighbors catch a little light.
    const distance2 = bounds ? ((cell.x-x)**2 + (cell.y-y)**2) / (pitch*pitch) : Infinity;
    const target = .115 * Math.max(0, 1 - distance2 / 2.1) ** 2;
    cell.light += (target - cell.light) * (target > cell.light ? .78 : .38);
    ctx.save();
    ctx.translate(cell.x,cell.y);
    ctx.globalAlpha = cell.strength * (.08 + pulse*(cell.glow ? .48 : .13));
    if(cell.glow && pulse > .05) {
      ctx.fillStyle = halo;
      ctx.fillRect(-70,-70,140,140);
    }
    ctx.globalAlpha += cell.light;
    ctx.fillStyle = '#ff2c47';
    ctx.fill(tile);
    ctx.restore();
  }
}
function tick(now) {
  if (!lastTime) lastTime = now;
  if (now - lastTime >= 65) {
    elapsed += Math.min(150, now - lastTime);
    lastTime = now;
    drawMatrix();
  }
  frame = requestAnimationFrame(tick);
}
function updateMotion() {
  cancelAnimationFrame(frame);
  const running = !paused && inView && !document.hidden;
  if (!running) {
    clearPointer();
    cells.forEach(cell => cell.light = 0);
    drawMatrix();
  }
  lastTime = 0;
  field.classList.toggle('paused', !running);
  const title = paused ? 'Play background animation' : 'Pause background animation';
  motion.title = title;
  motion.setAttribute('aria-label', title);
  motion.querySelector('path').setAttribute('d', paused ? 'M7 5l11 7-11 7Z' : 'M9 5v14M15 5v14');
  if (running) frame = requestAnimationFrame(tick);
}
motion.onclick = () => {paused = !paused; updateMotion()};
reduce.addEventListener('change', () => {paused = reduce.matches; updateMotion()});
new ResizeObserver(() => {
  field.style.height = one('.sources').offsetTop + 'px';
  if (field.clientWidth !== width || field.clientHeight !== height) layoutMatrix();
}).observe(one('.hero'));
new IntersectionObserver(([entry]) => {inView = entry.isIntersecting;updateMotion()}).observe(field);
document.addEventListener('visibilitychange', updateMotion);
layoutMatrix();
updateMotion();
