import io
import re

base = r'src\main\resources\assets\silverstar\shaders\core'
fsh = base + r'\cosmic_neo.fsh'
js = base + r'\cosmic_neo.json'

s = io.open(fsh, encoding='utf-8').read()
s = s.replace('uniform mat2 cosmicuvs[cosmiccount];\n', '')
s = s.replace('uniform mat2 cosmicuvs2[cosmiccount];\n', '')
io.open(fsh, 'w', encoding='utf-8', newline='\n').write(s)

t = io.open(js, encoding='utf-8').read()
t = re.sub(r'\n\s*\{ "name": "cosmicuvs2?".*?\},', '', t)
io.open(js, 'w', encoding='utf-8', newline='\n').write(t)
print('json left cosmicuvs:', t.count('cosmicuvs'))
print('fsh left cosmicuvs:', s.count('cosmicuvs'))
