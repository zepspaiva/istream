#!/usr/bin/env python3
"""Writes web/wall-day.svg and web/wall-evening.svg: run `python3 tools/make_wall.py web`."""
# The day and evening wall art (1920 x 1080) in the tablet's style: flat shapes, cream outlines offset from them.
import sys
def art(c):
    return f'''<svg xmlns="http://www.w3.org/2000/svg" width="1920" height="1080" viewBox="0 0 1920 1080">
<rect width="1920" height="1080" fill="{c['ground']}"/>
<circle cx="1480" cy="330" r="250" fill="{c['sun']}"/>
<rect x="980" y="400" width="640" height="250" rx="125" fill="{c['pill']}"/>
<rect x="1360" y="610" width="520" height="190" rx="95" fill="{c['pill2']}"/>
<circle cx="1110" cy="290" r="30" fill="{c['dot']}"/>
<g fill="none" stroke="{c['line']}" stroke-width="5" stroke-linecap="round" stroke-linejoin="round">
<circle cx="1514" cy="296" r="250"/>
<rect x="940" y="436" width="640" height="250" rx="125"/>
<rect x="1180" y="560" width="560" height="210" rx="105"/>
</g>
<path d="M0 760 C 260 730, 480 770, 760 800 S 1240 850, 1480 830 S 1760 800, 1920 815 L1920 1080 L0 1080Z" fill="{c['hill']}"/>
<path d="M0 760 C 260 730, 480 770, 760 800 S 1240 850, 1480 830 S 1760 800, 1920 815" fill="none" stroke="{c['line']}" stroke-width="5" stroke-linecap="round"/>
</svg>
'''
day = dict(ground='#EAE2D6', sun='#E9B872', pill='#E9E0D0', pill2='#DCCFBB', dot='#B4532F', line='#F7F3EB', hill='#E2D8C9')
night = dict(ground='#1C1511', sun='#5E3D2A', pill='#2A2019', pill2='#35281F', dot='#B4532F', line='#54412F', hill='#241B15')
out = sys.argv[1]
open(out + '/wall-day.svg', 'w').write(art(day))
open(out + '/wall-evening.svg', 'w').write(art(night))
