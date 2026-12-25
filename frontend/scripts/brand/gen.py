#!/usr/bin/env python3
"""Usine à marque — génère les SVG de mcp.alex-app.fr.

La gemme facettée est dérivée de l'image de référence (un cristal d'obsidienne
sur fond noir) : hexagone allongé, couronne à table, ceinture, pavillon en
chevrons, lumière venant du haut gauche. La géométrie ci-dessous a été extraite
de l'image (enveloppe convexe + simplification Douglas-Peucker), puis les
facettes ont été redrawn au trait. Une fenêtre sombre au cœur de la gemme
porte la balance de la justice (traits épaissis pour le logo et le favicon).

Sortie (depuis frontend/) :
  public/favicon.svg            gemme simplifiée, vive, lisible à 16 px
  public/brand/logo.svg         gemme complète, fond transparent
  public/brand/mask-icon.svg    silhouette unie (onglet épinglé Safari)
  public/brand/app-icon.svg     tuile sombre arrondie + gemme (logo d'app)
  public/brand/icon-tile.svg    tuile sombre pleine (apple-touch, PWA)
  public/brand/icon-maskable.svg  fond plein, gemme en zone de sécurité
  public/brand/og.svg           image Open Graph 1200×630

Usage : python3 scripts/brand/gen.py   (depuis frontend/)
"""
import os

ROOT = os.path.join(os.path.dirname(__file__), '..', '..')
PUBLIC = os.path.normpath(os.path.join(ROOT, 'public'))
BRAND = os.path.join(PUBLIC, 'brand')
os.makedirs(BRAND, exist_ok=True)

# --- géométrie (viewBox 512) ---------------------------------------------------
T   = (256, 20)    # pointe haute
UR  = (410, 150)   # épaule haute droite
LR  = (410, 338)   # épaule basse droite
B   = (256, 478)   # pointe basse
LL  = (102, 338)   # épaule basse gauche
UL  = (102, 150)   # épaule haute gauche
GL  = (102, 292)   # ceinture gauche
GR  = (410, 292)   # ceinture droite
CGL = (128, 292)   # ceinture, point de facettes gauche
CGR = (384, 292)   # ceinture, point de facettes droite
TBL = (172, 182)   # table gauche
TBR = (340, 182)   # table droite
TC  = (256, 182)   # centre de la table
AP  = (256, 334)   # apex des chevrons du pavillon
CL  = (170, 400)   # extrémité chevron basse gauche (sur l'arête LL-B)
CR  = (342, 400)   # extrémité chevron basse droite (sur l'arête LR-B)

def pts(*p):
    return ' '.join(f'{x},{y}' for x, y in p)

OUTLINE = pts(T, UR, LR, B, LL, UL)

FACETS = {
    'crown-left':   pts(T, UL, GL, CGL, TBL),
    'crown-right':  pts(T, UR, GR, CGR, TBR),
    'table-left':   pts(T, TBL, TC),
    'table-right':  pts(T, TC, TBR),
    'mid-left':     pts(TBL, TC, (256, 292), CGL),
    'mid-right':    pts(TC, TBR, CGR, (256, 292)),
    'pav-up-left':  pts(CGL, (256, 292), AP),
    'pav-up-right': pts((256, 292), CGR, AP),
    'pav-side-left':  pts(GL, CGL, AP, CL, LL),
    'pav-side-right': pts(GR, CGR, AP, CR, LR),
    'pav-kite':     pts(AP, CL, B, CR),
    'pav-low-left': pts(LL, CL, B),
    'pav-low-right': pts(LR, CR, B),
}

INNER_LINES = [
    (T, TBL), (T, TBR),          # arêtes de table depuis la pointe
    (TBL, TBR),                  # table
    (TBL, CGL), (TBR, CGR),      # facettes étoilées
    (TC, (256, 292)),            # arête centrale, couronne
    (GL, GR),                    # ceinture
    (CGL, AP), (CGR, AP),        # chevrons hauts
    (AP, CL), (AP, CR),          # chevrons bas
    ((256, 292), B),             # arête centrale, pavillon
]

def lines_svg(stroke, width, opacity):
    return '\n'.join(
        f'<path d="M{a[0]} {a[1]}L{b[0]} {b[1]}" stroke="{stroke}" stroke-width="{width}" stroke-opacity="{opacity}" stroke-linecap="round"/>'
        for a, b in INNER_LINES
    )

def defs(pfx, vivid=False):
    if vivid:
        g1, g2, g3, g4 = '#b7a0f5', '#8b5cf6', '#5b3fa8', '#33235c'
        edge1, edge2 = '#e4dbff', '#8b5cf6'
    else:
        g1, g2, g3, g4 = '#9d8bc0', '#654796', '#4d3970', '#2c1e46'
        edge1, edge2 = '#d9ccff', '#654796'
    return f'''<defs>
  <linearGradient id="{pfx}base" x1="120" y1="40" x2="400" y2="480" gradientUnits="userSpaceOnUse">
    <stop offset="0" stop-color="{g1}"/>
    <stop offset=".45" stop-color="{g2}"/>
    <stop offset=".8" stop-color="{g3}"/>
    <stop offset="1" stop-color="{g4}"/>
  </linearGradient>
  <linearGradient id="{pfx}edge" x1="102" y1="20" x2="410" y2="478" gradientUnits="userSpaceOnUse">
    <stop offset="0" stop-color="{edge1}" stop-opacity=".9"/>
    <stop offset=".5" stop-color="{edge1}" stop-opacity=".35"/>
    <stop offset="1" stop-color="{edge2}" stop-opacity=".5"/>
  </linearGradient>
  <radialGradient id="{pfx}shine" cx="0" cy="0" r="1" gradientTransform="matrix(150 -260 210 120 190 170)" gradientUnits="userSpaceOnUse">
    <stop offset="0" stop-color="#fff" stop-opacity=".32"/>
    <stop offset="1" stop-color="#fff" stop-opacity="0"/>
  </radialGradient>
  <linearGradient id="{pfx}win" x1="256" y1="98" x2="256" y2="400" gradientUnits="userSpaceOnUse">
    <stop offset="0" stop-color="#06040c"/><stop offset=".7" stop-color="#110c20"/><stop offset="1" stop-color="#1d1534"/>
  </linearGradient>
  <linearGradient id="{pfx}metal" x1="160" y1="126" x2="352" y2="372" gradientUnits="userSpaceOnUse">
    <stop offset="0" stop-color="#efe9ff"/><stop offset=".45" stop-color="#bfa8ff"/><stop offset="1" stop-color="#8b5cf6"/>
  </linearGradient>
</defs>'''

# --- balance de la justice, dans une fenêtre sombre au cœur de la gemme ----------
# Fenêtre : l'hexagone de la gemme réduit à 0.66 autour du centre (256, 249).
WINDOW = pts((256, 98), (358, 184), (358, 308), (256, 400), (154, 308), (154, 184))

def justice(pfx, bold=False):
    """Fenêtre + balance ; `bold` épaissit les traits pour les petites tailles."""
    k = 1.7 if bold else 1.0
    w = lambda v: f'{v * k:.1f}'
    pillar = 18 if bold else 12
    return f'''<polygon points="{WINDOW}" fill="url(#{pfx}win)"/>
  <path d="M154 184L256 98L358 184" stroke="#000" stroke-opacity=".55" stroke-width="{w(4)}" stroke-linejoin="round"/>
  <path d="M358 308L256 400L154 308" stroke="#cbb8ff" stroke-opacity=".4" stroke-width="{w(2.4)}" stroke-linejoin="round"/>
  <g fill="url(#{pfx}metal)" stroke="url(#{pfx}metal)" stroke-linecap="round" stroke-linejoin="round">
    <polygon points="256,124 267,143 256,162 245,143" stroke="none"/>
    <rect x="{256 - pillar / 2}" y="160" width="{pillar}" height="192" rx="3" stroke="none"/>
    <path d="M192 186Q222 164 256 176Q290 164 320 186" fill="none" stroke-width="{w(7)}"/>
    <circle cx="256" cy="176" r="{w(8)}" stroke="none"/>
    <circle cx="192" cy="186" r="6" fill="none" stroke-width="{w(4)}"/>
    <circle cx="320" cy="186" r="6" fill="none" stroke-width="{w(4)}"/>
    <path d="M192 192L168 264M192 192L216 264M320 192L296 264M320 192L344 264" fill="none" stroke-width="{w(3.4)}"/>
    <path d="M164 264H220Q216 288 192 288Q168 288 164 264Z" stroke="none"/>
    <path d="M292 264H348Q344 288 320 288Q296 288 292 264Z" stroke="none"/>
    <polygon points="240,346 272,346 288,364 224,364" stroke="none"/>
  </g>'''

def gem_group(pfx, vivid=False, facet_lines=True, line_opacity=0.32, bold=False):
    stroke = '#e9e2ff' if vivid else '#cbb8ff'
    overlays = {
        'crown-left':  ('#fff', .20),
        'table-left':  ('#fff', .26),
        'table-right': ('#fff', .10),
        'crown-right': ('#000', .10),
        'mid-left':    ('#fff', .08),
        'mid-right':   ('#000', .06),
        'pav-up-left': ('#fff', .10),
        'pav-up-right':('#000', .10),
        'pav-side-left': ('#000', .14),
        'pav-side-right':('#000', .22),
        'pav-kite':    ('#fff', .05),
        'pav-low-left':('#000', .20),
        'pav-low-right':('#000', .30),
    }
    ov = '\n'.join(
        f'<polygon points="{FACETS[k]}" fill="{c}" fill-opacity="{o}"/>'
        for k, (c, o) in overlays.items()
    )
    lines = lines_svg(stroke, 2.4, line_opacity) if facet_lines else ''
    return f'''<g>
  <polygon points="{OUTLINE}" fill="url(#{pfx}base)"/>
  {ov}
  <polygon points="{OUTLINE}" fill="url(#{pfx}shine)"/>
  <g fill="none">{lines}</g>
  <polygon points="{OUTLINE}" fill="none" stroke="url(#{pfx}edge)" stroke-width="4" stroke-linejoin="round"/>
  {justice(pfx, bold)}
</g>'''

def svg(body, vb='0 0 512 512', w=None, h=None):
    size = f' width="{w}" height="{h}"' if w else ''
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb}"{size} fill="none">{body}</svg>\n'

def write(path, content):
    with open(path, 'w') as f:
        f.write(content)
    print('écrit', os.path.relpath(path, ROOT), f'({len(content)} o)')

# --- 1. logo maître -------------------------------------------------------------
write(f'{BRAND}/logo.svg', svg(defs('g') + gem_group('g', bold=True)))

# --- 2. favicon simplifié -------------------------------------------------------
fav_lines = '\n'.join(
    f'<path d="M{a[0]} {a[1]}L{b[0]} {b[1]}" stroke="#efe9ff" stroke-width="7" stroke-opacity=".5" stroke-linecap="round"/>'
    for a, b in [(GL, GR), (TBL, TBR), (TC, (256, 292)), ((256, 292), B)]
)
fav = defs('f', vivid=True) + f'''<g>
  <polygon points="{OUTLINE}" fill="url(#fbase)"/>
  <polygon points="{pts(T, UL, GL, CGL, TBL)}" fill="#fff" fill-opacity=".18"/>
  <polygon points="{pts(T, TBL, TC)}" fill="#fff" fill-opacity=".24"/>
  <polygon points="{pts(LL, CL, B, CR, LR, GR, CGR, AP)}" fill="#000" fill-opacity=".16"/>
  <polygon points="{OUTLINE}" fill="url(#fshine)"/>
  <g fill="none">{fav_lines}</g>
  <polygon points="{OUTLINE}" fill="none" stroke="url(#fedge)" stroke-width="10" stroke-linejoin="round"/>
  {justice('f', bold=True)}
</g>'''
write(f'{PUBLIC}/favicon.svg', svg(fav))

# --- 3. mask-icon (Safari) ------------------------------------------------------
write(f'{BRAND}/mask-icon.svg', svg(f'<polygon points="{OUTLINE}" fill="#7c3aed"/>'))

# --- 4. tuiles ------------------------------------------------------------------
TILE = '#0e0b18'
halo = '''<radialGradient id="halo" cx="0" cy="0" r="1" gradientTransform="matrix(0 -240 240 0 256 250)" gradientUnits="userSpaceOnUse">
  <stop offset="0" stop-color="#7c3aed" stop-opacity=".32"/>
  <stop offset="1" stop-color="#7c3aed" stop-opacity="0"/>
</radialGradient>'''

write(f'{BRAND}/app-icon.svg', svg(defs('g') + f'''<rect width="512" height="512" rx="112" fill="{TILE}"/>
<rect x="1.5" y="1.5" width="509" height="509" rx="110.5" fill="none" stroke="#a882ff" stroke-opacity=".22" stroke-width="3"/>
{halo}
<rect width="512" height="512" rx="112" fill="url(#halo)"/>
<g transform="translate(256 252) scale(.78) translate(-256 -249)">{gem_group('g')}</g>'''))

write(f'{BRAND}/icon-tile.svg', svg(defs('g') + f'''<rect width="512" height="512" fill="{TILE}"/>
{halo}
<rect width="512" height="512" fill="url(#halo)"/>
<g transform="translate(256 252) scale(.8) translate(-256 -249)">{gem_group('g')}</g>'''))

write(f'{BRAND}/icon-maskable.svg', svg(defs('g') + f'''<rect width="512" height="512" fill="{TILE}"/>
{halo}
<rect width="512" height="512" fill="url(#halo)"/>
<g transform="translate(256 256) scale(.62) translate(-256 -249)">{gem_group('g')}</g>'''))

# --- 5. og-image ----------------------------------------------------------------
og = f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1200 630" width="1200" height="630" fill="none" font-family="Inter, system-ui, sans-serif">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1200" y2="630" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#0d0a18"/>
      <stop offset="1" stop-color="#0a0813"/>
    </linearGradient>
    <radialGradient id="glow" cx="0" cy="0" r="1" gradientTransform="matrix(0 -340 460 0 950 300)" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#7c3aed" stop-opacity=".4"/>
      <stop offset=".6" stop-color="#7c3aed" stop-opacity=".12"/>
      <stop offset="1" stop-color="#7c3aed" stop-opacity="0"/>
    </radialGradient>
    <radialGradient id="glow2" cx="0" cy="0" r="1" gradientTransform="matrix(0 -260 420 0 180 0)" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#8b5cf6" stop-opacity=".14"/>
      <stop offset="1" stop-color="#8b5cf6" stop-opacity="0"/>
    </radialGradient>
    <linearGradient id="title" x1="88" y1="300" x2="560" y2="380" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#c9b6ff"/>
      <stop offset="1" stop-color="#8b5cf6"/>
    </linearGradient>
    <pattern id="grid" width="64" height="64" patternUnits="userSpaceOnUse">
      <path d="M64 0H0v64" fill="none" stroke="#a882ff" stroke-opacity=".05"/>
    </pattern>
    <radialGradient id="gridmask" cx="0" cy="0" r="1" gradientTransform="matrix(560 0 0 420 240 120)" gradientUnits="userSpaceOnUse">
      <stop offset="0" stop-color="#fff"/>
      <stop offset="1" stop-color="#fff" stop-opacity="0"/>
    </radialGradient>
    <mask id="gridfade"><rect width="1200" height="630" fill="url(#gridmask)"/></mask>
    {defs('g').replace('<defs>', '').replace('</defs>', '')}
  </defs>

  <rect width="1200" height="630" fill="url(#bg)"/>
  <rect width="1200" height="630" fill="url(#grid)" mask="url(#gridfade)"/>
  <rect width="1200" height="630" fill="url(#glow2)"/>
  <rect width="1200" height="630" fill="url(#glow)"/>

  <!-- gemme -->
  <g transform="translate(952 318) scale(.94) translate(-256 -249)">{gem_group('g')}</g>

  <!-- marque -->
  <g transform="translate(104 86) scale(.105) translate(-256 -249)">{gem_group('g', bold=True)}</g>
  <text x="150" y="97" font-size="27" font-weight="700" fill="#f2effa" letter-spacing="-.3">mcp.alex-app.fr</text>

  <!-- promesse -->
  <text x="88" y="212" font-size="17" font-weight="600" letter-spacing="3.2" fill="#a882ff">SERVEUR MCP PUBLIC · SANS CLÉ NI INSCRIPTION</text>
  <text x="86" y="290" font-size="74" font-weight="700" letter-spacing="-2.2" fill="#f4f1fb">Le droit français,</text>
  <text x="86" y="376" font-size="74" font-weight="700" letter-spacing="-2.2" fill="url(#title)">à la source.</text>

  <text x="88" y="432" font-size="24" fill="#b6b1c8">Sept outils MCP pour vos assistants IA — et derrière, les API</text>
  <text x="88" y="466" font-size="24" fill="#b6b1c8">Légifrance et JUDILIBRE, conformes au contrat officiel.</text>

  <path d="M88 522h600" stroke="#a882ff" stroke-opacity=".18"/>
  <text x="88" y="562" font-size="19" fill="#8d87a3" font-family="ui-monospace, Menlo, monospace">1 845 958 articles · 219 804 décisions · mis à jour chaque soir</text>
</svg>
'''
write(f'{BRAND}/og.svg', og)