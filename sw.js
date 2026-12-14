// Obsidian offline cache: the page and its libraries load without internet; map tiles already seen stay available.
const V='obsidian-v66', TILES='obsidian-tiles', MAX_TILES=1500;
const CORE=['./','./index.html','./manifest.json','./icon-192.png','./icon-512.png','./adhan.mp3','./tone-calm.mp3','./tone-soft.mp3','./thumbs/base.jpg','./thumbs/mishkat.jpg','./thumbs/sukoon.jpg','./thumbs/ufuq.jpg','./thumbs/sky.jpg','./thumbs/sport.jpg','./thumbs/classic.jpg','./thumbs/dunes.jpg','./thumbs/hyper.jpg','./thumbs/sadu.jpg','./thumbs/paper.jpg','./thumbs/glass.jpg',
 'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.css',
 'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.js'];
self.addEventListener('install',e=>{e.waitUntil(caches.open(V).then(c=>Promise.all(CORE.map(u=>c.add(new Request(u,{mode:u.startsWith('http')?'no-cors':'same-origin'})).catch(()=>{})))).then(()=>self.skipWaiting()))});
self.addEventListener('activate',e=>{e.waitUntil(caches.keys().then(k=>Promise.all(k.filter(n=>n!==V&&n!==TILES).map(n=>caches.delete(n)))).then(()=>self.clients.claim()))});
async function trim(){const c=await caches.open(TILES),k=await c.keys();for(let i=0;i<k.length-MAX_TILES;i++)await c.delete(k[i])}
self.addEventListener('fetch',e=>{const r=e.request;if(r.method!=='GET')return;const u=new URL(r.url);
 if(u.hostname==='tile.openstreetmap.org'||(u.hostname==='tiles.openfreemap.org'&&!u.pathname.startsWith('/styles'))){e.respondWith(caches.open(TILES).then(async c=>{const hit=await c.match(r);if(hit)return hit;try{const res=await fetch(r);if(res.ok||res.type==='opaque'){c.put(r,res.clone());trim()}return res}catch(err){return hit||Response.error()}}));return}
 if(u.pathname.endsWith('version.txt'))return;
 if(u.hostname.includes('open-meteo')||u.hostname.includes('bigdatacloud'))return;
 // the page itself: newest copy when online, saved copy when offline
 if(r.mode==='navigate'||(u.origin===location.origin&&u.pathname.endsWith('.html'))){e.respondWith(caches.open(V).then(c=>fetch(r).then(res=>{if(res.ok)c.put('./index.html',res.clone());return res}).catch(()=>c.match('./index.html').then(h=>h||c.match('./')))));return}
 // libraries, fonts, icons: saved copy first, refreshed in the background
 e.respondWith(caches.open(V).then(async c=>{const hit=await c.match(r,{ignoreSearch:u.origin===location.origin});const net=fetch(r).then(res=>{if(res.ok||res.type==='opaque')c.put(r,res.clone());return res}).catch(()=>hit);return hit||net}));
});
