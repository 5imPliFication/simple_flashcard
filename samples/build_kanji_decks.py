"""Builds samples/jlpt-n4-kanji.json from the N4 kanji sheets (one CSV per unit).

Each sheet has two tables side by side: the unit's kanji (columns 0-6) and extra JLPT N4 kanji
(columns 8-14). Both have: #, Kanji, Hán Việt, On-yomi, Kun-yomi, Ý nghĩa, Ví dụ.
Each unit becomes one public deck. The card's term is the kanji; the definition holds the rest.

The kanji is blanked out in the examples (3時＿：さんじはん), otherwise in multiple choice the right
answer would be the only option that contains the kanji being asked about.

usage: python3 build_kanji_decks.py <folder with the CSVs> [output.json]
"""
import csv
import glob
import json
import re
import sys
import unicodedata
from pathlib import Path

MARKERS = re.compile(r'^[\s①②③④⑤➀➁➂➃➄*＊]+')


def lines(cell):
    return [l.strip() for l in cell.replace('\r', '').split('\n') if l.strip()]


def none_if_x(cell):
    return '' if cell.strip().upper() in ('', 'X') else cell


def join_readings(cell):
    """Readings, one per line, with "*" (rare reading) markers dropped. Keeps 「ただ（ただ.しい、ただ.す）」 together."""
    out = ''
    for line in lines(none_if_x(cell)):
        line = MARKERS.sub('', line).strip()
        line = re.sub(r'[\s　]*[(（]', '（', line).replace(')', '）')  # そな　(そな.える） → そな（そな.える）
        if not out:
            out = line
        elif out.count('（') > out.count('）'):  # still inside a bracket from the previous line
            out += line if out.endswith('、') else '、' + line
        else:
            out += '、' + line
    return out + '）' * (out.count('（') - out.count('）'))  # one sheet forgets to close a bracket


def katakana(s):
    """On-yomi are written in katakana; one sheet has いん for 員."""
    return ''.join(chr(ord(c) + 0x60) if 'ぁ' <= c <= 'ゖ' else c for c in s)


def example(line, kanji):
    line = MARKERS.sub('', line).strip()
    line = re.sub(r'\s+', ' ', line)
    return line.replace(kanji, '＿')


def card(row):
    _, kanji, hv, on, kun, meaning, examples = (c.strip() for c in row[:7])
    head = ' / '.join(MARKERS.sub('', l) for l in lines(hv))
    meaning = ', '.join(lines(meaning))
    on = katakana(join_readings(on))
    readings = ' · '.join(p for p in (f'On: {on}' if on else '',
                                      f'Kun: {join_readings(kun)}' if join_readings(kun) else '') if p)
    parts = [f'{head} · {meaning}' if meaning else head, readings, *(example(l, kanji) for l in lines(examples))]
    return {'term': kanji, 'definition': '\n'.join(p for p in parts if p)}


def unit_number(path, title):
    # Sheet titles use full-width digits (ユニット１３); file names are inconsistent (ユニッ13, ユニット14).
    digits = unicodedata.normalize('NFKC', title + ' ' + Path(path).stem)
    return int(re.search(r'(\d+)', digits).group(1))


def deck(path):
    rows = list(csv.reader(open(path, encoding='utf-8-sig')))
    header = next(i for i, r in enumerate(rows) if len(r) > 1 and r[1].strip() == 'Kanji')
    unit = unit_number(path, rows[1][0] if len(rows) > 1 else '')
    halves = [[r[off:off + 7] for r in rows[header + 1:] if len(r) >= off + 7 and r[off + 1].strip()] for off in (0, 8)]
    cards = [card(r) for half in halves for r in half]
    return unit, {
        'title': f'JLPT N4 kanji · Unit {unit}',
        'description': f'{len(cards)} kanji: the unit {unit} list ({len(halves[0])}) plus {len(halves[1])} more from N4. '
                       'Hán Việt, nghĩa, On/Kun và ví dụ.',
        'tags': ['kanji', 'jlpt-n4', 'japanese', 'tiếng-nhật'],
        'visibility': 'PUBLIC',
        'cards': cards,
    }


def main():
    src = sys.argv[1]
    out = Path(sys.argv[2] if len(sys.argv) > 2 else Path(__file__).with_name('jlpt-n4-kanji.json'))
    decks = [d for _, d in sorted(deck(p) for p in glob.glob(f'{src}/*.csv'))]
    out.write_text(json.dumps({'app': 'simple-flashcard', 'version': 1, 'decks': decks}, ensure_ascii=False, indent=2) + '\n',
                   encoding='utf-8')
    for d in decks:
        print(f"{d['title']}: {len(d['cards'])} cards")
    print('wrote', out)


if __name__ == '__main__':
    main()
