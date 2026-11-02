def rr(x1,y1,x2,y2,r):
    return f"M{x1+r},{y1}H{x2-r}A{r},{r} 0 0 1 {x2},{y1+r}V{y2-r}A{r},{r} 0 0 1 {x2-r},{y2}H{x1+r}A{r},{r} 0 0 1 {x1},{y2-r}V{y1+r}A{r},{r} 0 0 1 {x1+r},{y1}Z"
ax=46
SCALE=0.74
COILS=(30.5,35,39.5)
# Filled: solid shapes + slanted stroked coils (reads as a coil spring around the plunger).
fill_paths = " ".join([
    rr(ax-10,22.5,ax+10,27,1.8),               # spring cap / cam follower
    rr(ax-3,26,ax+3,46,1),                     # plunger
    rr(ax-12,45.5,ax+12,64.5,3),               # body
    rr(ax+10,48.5,ax+23,59.5,2),               # solenoid valve
    rr(ax+22,51.5,ax+28,56.5,1),               # connector
    rr(ax-8,64,ax+8,67.4,0.8),                 # lower body; gaps are O-ring grooves
    rr(ax-8,68.9,ax+8,71.3,0.8),
    rr(ax-8,72.8,ax+8,75.4,0.8),
    f"M{ax-6},75 L{ax+6},75 L{ax+2.2},84 Q{ax},86.5 {ax-2.2},84 Z",   # nozzle
])
coil_lines = "".join(f'<path d="M{ax-10},{y+2.2}L{ax+10},{y-1}"/>' for y in COILS) + f'<path d="M{ax-10},{44.2}L{ax+10},{42.4}"/>'

outline = "".join([
    f'<path d="{rr(ax-9,23.5,ax+9,27,1.5)}"/>',
    f'<path d="M{ax},27V45.5"/>',
    "".join(f'<path d="M{ax-9},{y+2.2}L{ax+9},{y-1}"/>' for y in COILS),
    f'<path d="{rr(ax-11,46,ax+11,64,3)}"/>',
    f'<path d="M{ax+11},50H{ax+21}V58H{ax+11}M{ax+21},52.5H{ax+26}V55.5H{ax+21}"/>',
    f'<path d="M{ax-7},64V75M{ax+7},64V75M{ax-7},68.2H{ax+7}M{ax-7},72H{ax+7}"/>',
    f'<path d="M{ax-6},75L{ax-2},84Q{ax},86 {ax+2},84L{ax+6},75"/>',
])

def icon(bg, fg, style, clip):
    c = '<clipPath id="m"><circle cx="54" cy="54" r="36"/></clipPath>' if clip else ''
    g = f'clip-path="url(#m)"' if clip else ''
    if style == "fill":
        art = f'<path fill="{fg}" d="{fill_paths}"/><g fill="none" stroke="{fg}" stroke-width="2.8" stroke-linecap="round">{coil_lines}</g>'
    else:
        art = f'<g fill="none" stroke="{fg}" stroke-width="3" stroke-linecap="round" stroke-linejoin="round">{outline}</g>'
    vb = "18 18 72 72" if clip else "0 0 108 108"
    # Art drawn at full size, shown at 74 % around the centre: inside the launcher safe zone.
    art = f'<g transform="translate(54 54) scale({SCALE}) translate(-54 -54.5)">{art}</g>'
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb}"><defs>{c}</defs><g {g}><rect width="108" height="108" fill="{bg}"/>{art}</g></svg>'

opts = [("A","fill","#00658E","#FFFFFF"),("B","fill","#C5E7FF","#004C6B"),("C","line","#00658E","#FFFFFF"),("D","line","#C5E7FF","#004C6B")]
for name, style, bg, fg in opts:
    open(f"{name}.svg","w").write(icon(bg, fg, style, clip=True))
# Themed-icon look (Android 13+ tints the monochrome layer with wallpaper colours).
open("E.svg","w").write(icon("#D8E2EC", "#2E4A5C", "fill", clip=True))
open("fill_paths.txt","w").write(fill_paths)
