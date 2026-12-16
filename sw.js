// Obsidian offline cache: the page and its libraries load without internet; map tiles already seen stay available.
const V='obsidian-v90', TILES='obsidian-tiles', OFFMAP='obsidian-offmap', MAX_TILES=6000;
const CORE=['./','./index.html','./manifest.json','./icon-192.png','./icon-512.png','./adhan.mp3','./tone-calm.mp3','./tone-soft.mp3','./thumbs/base.jpg','./thumbs/mishkat.jpg','./thumbs/sukoon.jpg','./thumbs/ufuq.jpg','./thumbs/sky.jpg','./thumbs/sport.jpg','./thumbs/classic.jpg','./thumbs/dunes.jpg','./thumbs/hyper.jpg','./thumbs/sadu.jpg','./thumbs/paper.jpg','./thumbs/glass.jpg','./intro/navy.mp4','./intro/silver.mp4','./intro/rise.mp4','./intro/earth.mp4','./intro/moon.mp4','./intro/navy.jpg','./intro/silver.jpg','./intro/rise.jpg','./intro/earth.jpg','./intro/moon.jpg','./intro/classic.jpg',
 'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.css',
 'https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.js'];
self.addEventListener('install',e=>{e.waitUntil(caches.open(V).then(c=>Promise.all(CORE.map(u=>c.add(new Request(u,{mode:u.startsWith('http')?'no-cors':'same-origin'})).catch(()=>{})))).then(()=>self.skipWaiting()))});
self.addEventListener('activate',e=>{e.waitUntil(caches.keys().then(k=>Promise.all(k.filter(n=>n!==V&&n!==TILES&&n!==OFFMAP).map(n=>caches.delete(n)))).then(()=>self.clients.claim()))});
async function trim(){const c=await caches.open(TILES),k=await c.keys();for(let i=0;i<k.length-MAX_TILES;i++)await c.delete(k[i])}
self.addEventListener('fetch',e=>{const r=e.request;if(r.method!=='GET')return;const u=new URL(r.url);
 if(u.hostname==='tile.openstreetmap.org'||(u.hostname==='tiles.openfreemap.org'&&!u.pathname.startsWith('/styles'))){e.respondWith(caches.open(TILES).then(async c=>{const hit=await c.match(r);if(hit)return hit;try{const res=await fetch(r);if(res.ok||res.type==='opaque'){c.put(r,res.clone());trim()}return res}catch(err){return hit||Response.error()}}));return}
 if(u.pathname.endsWith('version.txt'))return;
 // the saved region map lives inside the app; the app hands it over directly
 if(u.origin===location.origin&&u.pathname.includes('/_local/'))return;
 // map library, map fonts and styles for the saved map: kept in their own cache so updates don't wipe them
 // the region map file is saved by the page itself, never copied here
 if(u.pathname.endsWith('.pmtiles'))return;
 if(u.origin===location.origin&&u.pathname.includes('/offline/')){e.respondWith(caches.match(r).then(hit=>{const net=fetch(r).then(res=>{if(res.ok){const cl=res.clone();caches.open(OFFMAP).then(c=>c.put(r,cl))}return res});if(hit){net.catch(()=>{});return hit}return net}));return}
 // opening clips: kept whole in the cache and served in the pieces the video player asks for, so they play offline
 if(u.origin===location.origin&&u.pathname.endsWith('.mp4')){e.respondWith((async()=>{const c=await caches.open(V),key=new Request(u.origin+u.pathname);let full=await c.match(key);
  if(!full){try{const res=await fetch(key);if(res.ok){await c.put(key,res.clone());full=res}else return res}catch(err){return Response.error()}}
  const range=r.headers.get('range');if(!range)return full;const buf=await full.arrayBuffer(),n=buf.byteLength,m=/bytes=(\d*)-(\d*)/.exec(range)||[];let a=m[1]?+m[1]:0,b=m[2]?+m[2]:n-1;if(!m[1]&&m[2]){a=n-+m[2];b=n-1}b=Math.min(b,n-1);
  return new Response(buf.slice(a,b+1),{status:206,headers:{'Content-Type':'video/mp4','Content-Range':`bytes ${a}-${b}/${n}`,'Content-Length':String(b-a+1),'Accept-Ranges':'bytes'}})})());return}
 if(u.hostname.includes('open-meteo')||u.hostname.includes('bigdatacloud'))return;
 // the page itself: newest copy when online, saved copy when offline
 if(r.mode==='navigate'||(u.origin===location.origin&&u.pathname.endsWith('.html'))){e.respondWith(caches.open(V).then(c=>fetch(r).then(res=>{if(res.ok)c.put('./index.html',res.clone());return res}).catch(()=>c.match('./index.html').then(h=>h||c.match('./')))));return}
 // libraries, fonts, icons: saved copy first, refreshed in the background
 e.respondWith(caches.open(V).then(async c=>{const hit=await c.match(r,{ignoreSearch:u.origin===location.origin});const net=fetch(r).then(res=>{if(res.ok||res.type==='opaque')c.put(r,res.clone());return res}).catch(()=>hit);return hit||net}));
});
