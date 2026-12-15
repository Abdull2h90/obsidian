# Opens the live page with real internet and saves pictures of the clear map in a few theme setups.
from playwright.sync_api import sync_playwright
import json
cases=[('plain_dark',{'ob_mapauto':'0'}),('star_dark',{'ob_mapauto':'0','ob_theme':'star'}),('star_auto',{'ob_theme':'star'}),('plain_auto',{})]
with sync_playwright() as p:
    b=p.chromium.launch(args=['--use-gl=swiftshader','--enable-unsafe-swiftshader','--ignore-gpu-blocklist'])
    for name,ls in cases:
        ctx=b.new_context(viewport={'width':1280,'height':720},geolocation={'latitude':21.2142,'longitude':41.6331},permissions=['geolocation'],service_workers='block')
        pg=ctx.new_page();errs=[]
        pg.on('pageerror',lambda e:errs.append(str(e)))
        pg.on('console',lambda m:errs.append('console: '+m.text) if m.type=='error' else None)
        ls=dict(ls,ob_wel='0',ob_mapstyle='vec')
        pg.add_init_script('try{'+';'.join(f'localStorage.setItem({json.dumps(k)},{json.dumps(v)})' for k,v in ls.items())+'}catch(e){}')
        pg.goto('https://abdull2h90.github.io/obsidian/');pg.wait_for_timeout(20000)
        st=pg.evaluate("window.obOff?obOff():null")
        lay=pg.evaluate("(()=>{try{return obGmap().getStyle().layers.filter(l=>l.type==='line'&&/transportation/.test(l['source-layer']||'')).slice(0,6).map(l=>[l.id,obGmap().getPaintProperty(l.id,'line-color')])}catch(e){return String(e)}})()")
        pg.screenshot(path=f'shots/{name}.png')
        print(name,st,json.dumps(lay,ensure_ascii=False)[:600],errs[:6],flush=True)
        ctx.close()
    b.close()
