import math
def circle(cx, cy, rad, turns, a0=0, n=None, sign=1):
    n = n or int(48*turns)
    return [[cx+rad*math.cos(a0+sign*2*math.pi*turns*k/n), cy+rad*math.sin(a0+sign*2*math.pi*turns*k/n)] for k in range(n+1)]
def lerp(a, b, n): return [[a[0]+(b[0]-a[0])*k/n, a[1]+(b[1]-a[1])*k/n] for k in range(n+1)]
