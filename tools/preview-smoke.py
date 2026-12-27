"""Run only on the dedicated Docker emulator with the demo server running."""
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

command = str(Path(__file__).with_name('android-preview').resolve())


def adb(*args):
    return subprocess.check_output([command, 'adb', *args], text=True, timeout=25)


def screen():
    result = adb('exec-out', 'uiautomator', 'dump', '/dev/tty')
    if '<hierarchy' not in result:
        return []
    tree = ET.fromstring(result[result.index('<hierarchy'):result.index('</hierarchy>')+12])
    return [n.attrib for n in tree.iter('node') if n.get('package') == 'music.grove']


def tap(node):
    x, y, right, bottom = map(int, re.findall(r'\d+', node['bounds']))
    adb('shell', 'input', 'tap', str((x+right)//2), str((y+bottom)//2))


def find(label):
    for _ in range(5):
        for n in screen():
            if label in (n.get('text'), n.get('content-desc')):
                return n
        time.sleep(.5)
    raise RuntimeError(f'Missing {label}. Inspect tools/android-preview logs')


def login():
    for i, value in enumerate(['http://10.0.2.2:4533', 'demo', 'demo']):
        fields = [n for n in screen() if n['class'].endswith('EditText')]
        tap(fields[i])
        adb('shell', 'input', 'text', value)
        time.sleep(.5)
        if 'mInputShown=true' in adb('shell', 'dumpsys', 'input_method'):
            adb('shell', 'input', 'keyevent', 'BACK')
    tap(find('Sign in'))


if __name__ == '__main__':
    adb('shell', 'am', 'force-stop', 'music.grove')
    adb('shell', 'am', 'start', '-W', '-n', 'music.grove/.MainActivity')
    time.sleep(2)
    if any(n['class'].endswith('EditText') for n in screen()):
        login()
    tap(find('Test album'))
    tap(find('Play all'))
    find('Pause')
    print('Playback started')
    time.sleep(3)
    adb('shell', 'am', 'force-stop', 'music.grove')
    adb('shell', 'am', 'start', '-n', 'music.grove/.MainActivity')
    find('Playback test')
    tap(find('Play'))
    find('Pause')
    print('Queue restored and resumed')
