# Real-internet check: map online, then internet off, then theme changes and a reload while offline.
from playwright.sync_api import sync_playwright
import json
def st(pg):
    return pg.evaluate("(()=>{try{const g=obGmap();return {off:obOff(),style:g&&g.isStyleLoaded(),tiles:g&&g.areTilesLoaded(),err:window.__mapErr||'',src:g&&Object.keys(g.getStyle().sources)}}catch(e){return String(e)}})()")
with sync_playwright() as p:
    b=p.chromium.launch(args=['--use-gl=swiftshader','--enable-unsafe-swiftshader','--ignore-gpu-blocklist'])
    ctx=b.new_context(viewport={'width':1280,'height':720},geolocation={'latitude':21.2142,'longitude':41.6331},permissions=['geolocation'])
    pg=ctx.new_page();errs=[]
    pg.on('pageerror',lambda e:errs.append(str(e)))
    pg.on('console',lambda m:errs.append('console: '+m.text[:200]) if m.type=='error' else None)
    pg.add_init_script("try{localStorage.setItem('ob_wel','0');localStorage.setItem('ob_mapstyle','vec');localStorage.setItem('ob_mapauto','0');localStorage.setItem('ob_theme','star')}catch(e){}")
    pg.goto('https://abdull2h90.github.io/obsidian/');pg.wait_for_timeout(8000);pg.reload();pg.wait_for_timeout(15000)
    print('1 online',st(pg),flush=True);pg.screenshot(path='shots/1_online.png')
    ctx.set_offline(True);pg.wait_for_timeout(20000)
    print('2 net off',st(pg),flush=True);pg.screenshot(path='shots/2_off.png')
    for i,l in enumerate(['mishkat','sky','dunes','']):
        pg.evaluate(f"obLay('{l}')");pg.wait_for_timeout(9000)
        print('3 layout',l or 'base',st(pg),flush=True);pg.screenshot(path=f'shots/3_lay{i}_{l or "base"}.png')
    pg.reload();pg.wait_for_timeout(15000)
    print('4 reload offline',st(pg),flush=True);pg.screenshot(path='shots/4_reload_off.png')
    print('errors',errs[:15])
    b.close()
