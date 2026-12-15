// Collects everything the map needs to work with no internet into ./offline
import fs from 'fs';import path from 'path';
const W=process.argv[2],O='offline';fs.mkdirSync(O+'/fonts',{recursive:true});fs.mkdirSync(O+'/sprites',{recursive:true});
const cp=(a,b)=>fs.copyFileSync(path.join(W,'node_modules',a),path.join(O,b));
cp('maplibre-gl/dist/maplibre-gl.js','maplibre-gl.js');cp('maplibre-gl/dist/maplibre-gl.css','maplibre-gl.css');
cp('pmtiles/dist/pmtiles.js','pmtiles.js');cp('@mapbox/mapbox-gl-rtl-text/mapbox-gl-rtl-text.js','rtl-text.js');
const B=await import(path.join(W,'node_modules/@protomaps/basemaps/dist/index.js').replace(/\\/g,'/')).catch(async()=>await import(path.join(W,'node_modules/@protomaps/basemaps/dist/esm/index.js')));
const fonts=new Set();
for(const fl of ['dark','light']){
  const layers=B.layers('protomaps',B.namedFlavor(fl),{lang:'ar'});
  JSON.stringify(layers,(k,v)=>{if(k==='text-font'&&Array.isArray(v))v.flat(9).forEach(f=>typeof f==='string'&&/[A-Z]/.test(f)&&fonts.add(f));return v});
  const style={version:8,glyphs:'./fonts/{fontstack}/{range}.pbf',sprite:new URL('./sprites/'+fl,'https://x/').pathname.replace(/^\//,'./'),
    sources:{protomaps:{type:'vector',url:'pmtiles://MAPURL',attribution:'© OpenStreetMap · Protomaps'}},layers};
  fs.writeFileSync(`${O}/style-${fl}.json`,JSON.stringify(style));
  for(const ext of ['.json','.png','@2x.json','@2x.png']){const r=await fetch(`https://protomaps.github.io/basemaps-assets/sprites/v4/${fl}${ext}`);if(r.ok)fs.writeFileSync(`${O}/sprites/${fl}${ext}`,Buffer.from(await r.arrayBuffer()))}
}
// only the letter ranges we use: Latin, Arabic, punctuation
const R=[[0,255],[256,511],[1536,1791],[1792,2047],[8192,8447],[64256,64511],[64512,64767],[64768,65023],[65024,65279]];
const list=[];
for(const f of fonts){fs.mkdirSync(`${O}/fonts/${f}`,{recursive:true});
  for(const [a,b] of R){const u=`https://protomaps.github.io/basemaps-assets/fonts/${encodeURIComponent(f)}/${a}-${b}.pbf`;const r=await fetch(u);if(r.ok){fs.writeFileSync(`${O}/fonts/${f}/${a}-${b}.pbf`,Buffer.from(await r.arrayBuffer()));list.push(`./offline/fonts/${f}/${a}-${b}.pbf`)}}}
const files=['maplibre-gl.js','maplibre-gl.css','pmtiles.js','rtl-text.js','style-dark.json','style-light.json'].map(x=>'./offline/'+x)
  .concat(fs.readdirSync(O+'/sprites').map(x=>'./offline/sprites/'+x)).concat(list);
fs.writeFileSync(`${O}/files.json`,JSON.stringify(files));
console.log('fonts',[...fonts],'files',files.length);
