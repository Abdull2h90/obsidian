// Collects everything the map needs to work with no internet into ./offline
import fs from 'fs';import path from 'path';import {createRequire} from 'module';import {pathToFileURL} from 'url';
const W=process.argv[2],O='offline';fs.mkdirSync(O+'/fonts',{recursive:true});fs.mkdirSync(O+'/sprites',{recursive:true});
const walk=d=>fs.readdirSync(d,{withFileTypes:true}).flatMap(e=>e.isDirectory()?walk(path.join(d,e.name)):[path.join(d,e.name)]);
const find=(pkg,re)=>{const all=walk(path.join(W,'node_modules',pkg)).filter(f=>re.test(path.basename(f)));all.sort((a,b)=>a.length-b.length);if(!all.length)throw new Error('missing '+pkg+' '+re);console.log('use',all[0]);return all[0]};
fs.copyFileSync(find('maplibre-gl',/^maplibre-gl\.js$/),O+'/maplibre-gl.js');fs.copyFileSync(find('maplibre-gl',/^maplibre-gl\.css$/),O+'/maplibre-gl.css');
fs.copyFileSync(find('pmtiles',/^pmtiles\.js$|^index\.js$/),O+'/pmtiles.js');
fs.copyFileSync(find('@mapbox/mapbox-gl-rtl-text',/^mapbox-gl-rtl-text\.js$/),O+'/rtl-text.js');
console.log('pmtiles files',walk(path.join(W,'node_modules/pmtiles/dist')).map(f=>path.basename(f)).join(' '));
console.log('rtl files',walk(path.join(W,'node_modules/@mapbox/mapbox-gl-rtl-text')).map(f=>path.basename(f)).join(' '));
const req=createRequire(path.join(W,'package.json'));const B=await import(pathToFileURL(req.resolve('@protomaps/basemaps')).href);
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
