"""Prometheus NaN denotes an unavailable gauge. Encode it as JSON null."""
import json
from report import ROOT
for p in ROOT.glob('*-service/performance-test/pairs/*/*.json'):
    text=p.read_text()
    if ': NaN' in text:
        p.write_text(json.dumps(json.loads(text,parse_constant=lambda _:None),indent=1,ensure_ascii=False,allow_nan=False))
