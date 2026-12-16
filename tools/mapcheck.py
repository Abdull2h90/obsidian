# Real-internet check: download the region map, go offline, drive to a place never seen online.
from playwright.sync_api import sync_playwright
import json
def st(pg):
    return pg.evaluate("(()=>{try{const g=obGmap();return {off:obOff(),err:window.__offErr||window.__mapErr||''}}catch(e){return String(e)}})()")
with sync_playwright() as p:
    b=p.chromium.launch(args=['--use-gl=swiftshader','--enable-unsafe-swiftshader','--ignore-gpu-blocklist'])
    ctx=b.new_context(viewport={'width':1280,'height':720},geolocation={'latitude':21.2142,'longitude':41.6331},permissions=['geolocation'])
    pg=ctx.new_page();errs=[]
    pg.on('pageerror',lambda e:errs.append(str(e)))
    pg.add_init_script("try{localStorage.setItem('ob_wel','0');localStorage.setItem('ob_mapstyle','vec');localStorage.setItem('ob_mapauto','0');localStorage.setItem('ob_theme','star');localStorage.setItem('ob_g_night','#C9B37E');localStorage.setItem('ob_bgc_','#060B1A,#13224A');localStorage.setItem('ob_mode','night')}catch(e){}")
    pg.goto('https://abdull2h90.github.io/obsidian/');pg.wait_for_timeout(8000);pg.reload();pg.wait_for_timeout(12000)
    print('1 online',st(pg),flush=True);pg.screenshot(path='shots/1_online.png')
    pg.evaluate("document.getElementById('setBtn').click()");pg.wait_for_timeout(500);pg.evaluate("shTab('map')");pg.wait_for_timeout(300)
    pg.click('#offDl')
    for i in range(90):
        pg.wait_for_timeout(1000);t=pg.inner_text('#offInfo')
        if 'تم' in t or 'انقطع' in t or 'ما قدرت' in t:break
    print('2 download',t,flush=True)
    pg.keyboard.press('Escape');pg.reload();pg.wait_for_timeout(8000)
    ctx.set_offline(True);pg.wait_for_timeout(12000)
    print('3 net off',st(pg),flush=True);pg.screenshot(path='shots/3_off.png')
    for name,la,ln in [('taif',21.2703,40.4158),('makkah',21.4225,39.8262),('turabah',21.2142,41.6331)]:
        ctx.set_geolocation({'latitude':la,'longitude':ln});pg.wait_for_timeout(15000)
        print('4',name,st(pg),flush=True);pg.screenshot(path=f'shots/4_{name}.png')
    pg.evaluate("obLay('sky')");pg.wait_for_timeout(9000);print('5 sky',st(pg));pg.screenshot(path='shots/5_sky.png')
    pg.reload();pg.wait_for_timeout(15000);print('6 reload offline',st(pg));pg.screenshot(path='shots/6_reload.png')
    pg.evaluate("localStorage.setItem('ob_mapstyle','inv')");pg.reload();pg.wait_for_timeout(15000)
    print('7 dim colour offline',st(pg),pg.evaluate('!!window.maplibregl'));pg.screenshot(path='shots/7_inv.png')
    print('errors',errs[:10])
    b.close()
