import io

base = r'src\main\resources\assets\silverstar\shaders\core'
fsh = base + r'\cosmic_neo.fsh'
js = base + r'\cosmic_neo.json'

s = io.open(fsh, encoding='utf-8').read()

s = s.replace('    vec4 mask = texture(Sampler0, texture0.xy + texCoord0.xy * texture0.zw);',
              '    vec4 mask = texture(Sampler0, texCoord0.xy);')

# 字形走 Sampler1（我们单独一张 160x64 的条带），遮罩仍走 Sampler0（物品图集）
s = s.replace('tcol = texture(Sampler0, cosmictex);', 'tcol = texture(Sampler1, cosmictex);')

io.open(fsh, 'w', encoding='utf-8', newline='\n').write(s)
print('mask line ok:', 'vec4 mask = texture(Sampler0, texCoord0.xy);' in s)
print('glyph sampler1:', s.count('texture(Sampler1'))

t = io.open(js, encoding='utf-8').read()
if '"Sampler1"' not in t:
    t = t.replace('{ "name": "Sampler0" },', '{ "name": "Sampler0" },\n    { "name": "Sampler1" },')
io.open(js, 'w', encoding='utf-8', newline='\n').write(t)
print('json samplers:', t.count('"name": "Sampler'))
