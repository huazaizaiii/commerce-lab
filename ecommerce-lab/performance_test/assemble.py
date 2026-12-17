from pathlib import Path
s=Path('summary.md').read_text()
text=Path('intro.md').read_text()+s[s.index('## 默认'):s.index('## 相同')]+Path('notes.md').read_text()
text+='\n## 八阶段截图\n\n以下为 Chrome 打开的本次离线结果看板，使用各阶段的真实压测文件。点击阶段链接查看全部轮次、CRUD 明细及服务指标。\n'
from results import names
for i,n in enumerate(names):
 text+=f'\n### [V{i} · {n}](V{i}.md)\n\n![V{i} {n} 压测结果](screenshots/v{i}.png)\n'
Path('README.md').write_text(text)
