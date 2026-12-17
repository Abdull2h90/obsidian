// Reads the saved region map and writes the small lists the travel screens need (works with no internet later):
//   offline/places.json  — cities, towns and villages with their position
//   offline/roadpois.json — fuel stations and mosques that sit right on main roads (not inside neighbourhoods)
import fs from 'fs';import path from 'path';import {createRequire} from 'module';import {pathToFileURL} from 'url';
const W=process.argv[2];const req=createRequire(path.join(W,'package.json'));
const PM=await import(pathToFileURL(req.resolve('pmtiles')).href);const PMTiles=PM.PMTiles||(PM.default&&PM.default.PMTiles)||req('pmtiles').PMTiles;const {VectorTile}=req('@mapbox/vector-tile');const Pbf=req('pbf');
const fd=fs.openSync('offline/region.pmtiles','r');
const src={getKey:()=>'r',getBytes:async(o,l)=>{const b=Buffer.alloc(l);fs.readSync(fd,b,0,l,o);return {data:b.buffer.slice(b.byteOffset,b.byteOffset+l)}}};
const P=new PMTiles(src);const H=await P.getHeader();
const box=[H.minLon,H.minLat,H.maxLon,H.maxLat];console.log('box',box,'zoom',H.minZoom,H.maxZoom);
const t2=(lon,lat,z)=>{const n=2**z;return [Math.floor((lon+180)/360*n),Math.floor((1-Math.log(Math.tan(lat*Math.PI/180)+1/Math.cos(lat*Math.PI/180))/Math.PI)/2*n)]};
async function each(z,fn){const [x0,y0]=t2(box[0],box[3],z),[x1,y1]=t2(box[2],box[1],z);let n=0;
 for(let x=x0;x<=x1;x++)for(let y=y0;y<=y1;y++){const r=await P.getZxy(z,x,y);if(!r||!r.data)continue;n++;
  const vt=new VectorTile(new Pbf(new Uint8Array(r.data)));await fn(vt,x,y,z)}return n}
const kinds={};const nm=p=>p['name:ar']||p.name||'';
// places
const places=new Map();
for(const z of [8,10,12]){await each(z,(vt,x,y)=>{const L=vt.layers.places;if(!L)return;for(let i=0;i<L.length;i++){const f=L.feature(i),p=f.properties;kinds['place:'+p.kind+'/'+(p.kind_detail||'')]=(kinds['place:'+p.kind+'/'+(p.kind_detail||'')]||0)+1;
  if(p.kind!=='locality')continue;const g=f.toGeoJSON(x,y,z).geometry;if(g.type!=='Point')continue;const n=nm(p);if(!n)continue;
  const k=n+'|'+g.coordinates.map(v=>v.toFixed(2)).join(',');if(!places.has(k))places.set(k,{n,lon:+g.coordinates[0].toFixed(5),lat:+g.coordinates[1].toFixed(5),pop:+p.population||0,r:p.population_rank||0,mz:p.min_zoom||0,kd:p.kind_detail||''})}})}
// main roads (z12) → segment grid
const segs=[];const G=new Map(),cell=0.01;const gk=(a,b)=>Math.floor(a/cell)+','+Math.floor(b/cell);
await each(12,(vt,x,y)=>{const L=vt.layers.roads;if(!L)return;for(let i=0;i<L.length;i++){const f=L.feature(i),p=f.properties;kinds['road:'+p.kind+'/'+(p.kind_detail||'')]=(kinds['road:'+p.kind+'/'+(p.kind_detail||'')]||0)+1;
 if(!(p.kind==='highway'||/^(trunk|primary|motorway)/.test(p.kind_detail||'')))continue;const g=f.toGeoJSON(x,y,12).geometry;const lines=g.type==='LineString'?[g.coordinates]:g.coordinates;
 for(const ln of lines)for(let j=1;j<ln.length;j++){const s=[ln[j-1],ln[j]];const id=segs.push(s)-1;
  const a=Math.min(s[0][0],s[1][0]),b=Math.max(s[0][0],s[1][0]),c=Math.min(s[0][1],s[1][1]),d=Math.max(s[0][1],s[1][1]);
  for(let u=Math.floor(a/cell);u<=Math.floor(b/cell);u++)for(let v=Math.floor(c/cell);v<=Math.floor(d/cell);v++){const k=u+','+v;if(!G.has(k))G.set(k,[]);G.get(k).push(id)}}}});
const km=(a,b)=>{const R=6371,dl=(b[1]-a[1])*Math.PI/180,dn=(b[0]-a[0])*Math.PI/180,x=Math.sin(dl/2)**2+Math.cos(a[1]*Math.PI/180)*Math.cos(b[1]*Math.PI/180)*Math.sin(dn/2)**2;return 2*R*Math.asin(Math.sqrt(x))};
const near=(pt)=>{let best=9;const u0=Math.floor(pt[0]/cell),v0=Math.floor(pt[1]/cell);for(let u=u0-1;u<=u0+1;u++)for(let v=v0-1;v<=v0+1;v++){for(const id of G.get(u+','+v)||[]){const [A,B]=segs[id];
 const kx=Math.cos(pt[1]*Math.PI/180),ax=(B[0]-A[0])*kx,ay=B[1]-A[1],px=(pt[0]-A[0])*kx,py=pt[1]-A[1],L2=ax*ax+ay*ay,t=L2?Math.max(0,Math.min(1,(px*ax+py*ay)/L2)):0;
 const q=[A[0]+(B[0]-A[0])*t,A[1]+(B[1]-A[1])*t];best=Math.min(best,km(pt,q))}}return best};
// fuel and mosques
const pois=new Map(),fuelAll=new Map();
await each(15,(vt,x,y)=>{const L=vt.layers.pois;if(!L)return;for(let i=0;i<L.length;i++){const f=L.feature(i),p=f.properties;kinds['poi:'+p.kind]=(kinds['poi:'+p.kind]||0)+1;
 const t=p.kind==='fuel'?'f':(p.kind==='place_of_worship'&&(!p.religion||p.religion==='muslim'))||p.kind==='mosque'?'m':null;if(!t)continue;
 const g=f.toGeoJSON(x,y,15).geometry;let c=g.type==='Point'?g.coordinates:(g.type==='Polygon'?g.coordinates[0][0]:null);if(!c)continue;
 if(t==='f'){const k2=c.map(v=>v.toFixed(4)).join(',');if(!fuelAll.has(k2))fuelAll.set(k2,[+c[0].toFixed(5),+c[1].toFixed(5)])}
 const d=near(c);if(d>0.3)continue;const k=t+c.map(v=>v.toFixed(4)).join(',');if(!pois.has(k))pois.set(k,{t,n:nm(p),lon:+c[0].toFixed(5),lat:+c[1].toFixed(5)})}});
const top=Object.entries(kinds).sort((a,b)=>b[1]-a[1]).slice(0,60);console.log(JSON.stringify(top));
const pl=[...places.values()];fs.writeFileSync('offline/places.json',JSON.stringify(pl));
fs.writeFileSync('offline/fuel.json',JSON.stringify([...fuelAll.values()]));console.log('all fuel',fuelAll.size);
const po=[...pois.values()];fs.writeFileSync('offline/roadpois.json',JSON.stringify(po));
console.log('places',pl.length,'fuel',po.filter(p=>p.t==='f').length,'mosques',po.filter(p=>p.t==='m').length);
console.log('sample',JSON.stringify(pl.filter(p=>/الطائف|تربة|الحوية|رنية|الخرمة|مكة|جدة/.test(p.n)).slice(0,20)));
