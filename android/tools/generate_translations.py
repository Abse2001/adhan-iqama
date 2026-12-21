from pathlib import Path
from xml.sax.saxutils import escape
import re
rows=[]
for line in Path('tools/translations.tsv').read_text(encoding='utf-8').splitlines():
    parts=line.split('|')
    assert len(parts)==4 and re.fullmatch(r'[a-z][a-z_0-9]*',parts[0]) and all(parts), line
    forms=[set(re.findall(r'%\d+\$[sd]',s)) for s in parts[1:]]
    assert forms[0]==forms[1]==forms[2], parts[0]
    rows.append(parts)
assert len({row[0] for row in rows})==len(rows)
for i, qualifier in enumerate(('values','values-ar','values-sq'),1):
    p=Path('res')/qualifier
    p.mkdir(exist_ok=True)
    def xml(text):
        return escape(text.replace('\\','\\\\').replace("'", "\\'").replace('"','\\"'))
    (p/'strings.xml').write_text('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'+'\n'.join(
      f'    <string name="{r[0]}">{xml(r[i])}</string>' for r in rows)+'\n</resources>\n',encoding='utf-8')
print(f'{len(rows)} localized strings per language')
