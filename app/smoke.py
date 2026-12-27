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
js("$('words').click()"); time.sleep(5); print('words:', js("$('heard').textContent"))
