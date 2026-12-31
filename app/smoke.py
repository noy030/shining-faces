import json, subprocess, time, urllib.request
import websocket
page = [t for t in json.load(urllib.request.urlopen('http://localhost:9222/json')) if 'shining' in t['url']][0]
ws = websocket.create_connection(page['webSocketDebuggerUrl'], suppress_origin=True, timeout=60)
n = 0
def js(code):
    global n
    n += 1
    ws.send(json.dumps({'id': n, 'method': 'Runtime.evaluate', 'params': {'expression': code, 'awaitPromise': True, 'returnByValue': True, 'userGesture': True}}))
    while True:
        m = json.loads(ws.recv())
        if m.get('id') == n: return m['result'].get('result', {}).get('value', m['result'])
adb = lambda *a: subprocess.run(['adb', 'shell', *a], capture_output=True, text=True).stdout.strip()
print('url', page['url'], '| items', js('ITEMS.length'), '| browser', js('navigator.userAgent'))
print('aes', js("command('LIGHT',50).then(a=>[...a].map(b=>b.toString(16).padStart(2,'0')).join(''))"))
js("$('connect').click()"); time.sleep(14); print('connect:', js("$('status').textContent"))
js("$('sounds').click()"); time.sleep(20); print('sounds:', js("$('heard').textContent"), '| classifier', js('!!classifier'))
js("window.ticks=0; setInterval(()=>ticks++,100)")
time.sleep(5); print('ticks in 5 s, screen on:', js('ticks'))
adb('input', 'keyevent', '26'); time.sleep(3); print('screen:', adb('dumpsys power | grep mWakefulness=')); js('ticks=0; phase=0')
time.sleep(60); print('ticks in 60 s, screen locked:', js('ticks'), '| still listening:', js("mode + ' ' + $('heard').textContent"), '| mic', js("stream && stream.getAudioTracks()[0].readyState + ' muted ' + stream.getAudioTracks()[0].muted"), '| hidden', js('document.hidden'))
adb('input', 'keyevent', '26'); adb('wm', 'dismiss-keyguard'); time.sleep(2)
P = 'io.github.noy030.shiningfaces'
js("$('sounds').click()")
js('''window.OUT=[]; window.T0=Date.now(); const was=ShiningApp.event; ShiningApp.event=(t,v)=>{ if(t==='speech') OUT.push(((Date.now()-T0)/1000).toFixed(1)+' '+JSON.stringify(v)); was(t,v) }''')
for voice, lang in (('en', 'en-US'), ('he', 'he-IL')):
    print(voice, adb(f'run-as {P} mkdir -p files; run-as {P} cp /data/local/tmp/{voice}.pcm files/speech.pcm; run-as {P} ls -la files/speech.pcm'))
    js(f"OUT.length=0; T0=Date.now(); const orig=NativeApp.call.bind(NativeApp); void 0") if False else js("OUT.length=0; T0=Date.now()")
    js(f"$('words').click(); recognizer.lang; NativeApp.call(0,'listen',JSON.stringify({{lang:'{lang}'}}))")
    if voice == 'he': adb('input', 'keyevent', '26')
    time.sleep(28)
    print(f'--- {voice}:', js("$('heard').textContent + ' | ' + $('said').textContent + ' | ' + $('engine').textContent"))
    for line in js('OUT') or []: print('   ', line[:260])
    js("$('words').click()")
adb(f'run-as {P} rm files/speech.pcm')
js("OUT.length=0; T0=Date.now(); $('words').click()"); time.sleep(20)
print('--- microphone:', js("$('heard').textContent + ' | ' + $('engine').textContent")); print(js('OUT'))
