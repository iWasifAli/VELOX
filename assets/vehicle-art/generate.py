"""Blender 4.3. Build original VELOX vehicle meshes and transparent studio posters."""
import bpy, bmesh
from math import pi, sin, cos, sqrt, radians
from mathutils import Vector
from pathlib import Path
import os, sys

ROOT = Path(__file__).resolve().parents[2]
OUT = Path(os.getenv('VELOX_OUTPUT', ROOT / 'web/site/public/models'))
OUT.mkdir(parents=True, exist_ok=True)
# Total length, half-width, tyre radius, ground clearance, belt height, roof height,
# axle locations, A-pillar foot / crown, roof trailing edge, rear glass foot, paint.
cars = {
    'civic-x': (4.63,.8995,.3215,.153,.906,1.433,-1.41,1.29,-1.298,-.314,.52,1.936,'F2F4F6'),
    'cultus-2007': (3.845,.795,.289,.159,.845,1.38,-1.105,1.26,-.955,-.263,1.29,1.787,'B9C0C6'),
    'sedan': (4.82,.925,.35,.17,1.01,1.49,-1.50,1.41,-1.18,-.35,.74,1.63,'354F6C'),
    'hatchback': (4.04,.87,.32,.16,.963,1.49,-1.25,1.21,-1.21,-.43,1.02,1.78,'16A99B'),
    'suv': (4.83,.98,.41,.23,1.125,1.78,-1.49,1.44,-1.25,-.48,1.54,2.17,'EAE6DB'),
    'pickup': (5.33,.99,.424,.27,1.18,1.84,-1.71,1.50,-1.54,-.82,.65,.96,'B95328'),
    'van': (4.72,.90,.349,.19,1.06,1.99,-1.45,1.44,-1.97,-1.24,1.91,2.22,'859CA5'),
    'wagon': (4.88,.925,.345,.17,1.02,1.53,-1.49,1.45,-1.20,-.41,1.57,2.20,'456A5B'),
    'coupe': (4.48,.946,.347,.132,.898,1.298,-1.38,1.32,-.98,-.07,.50,1.68,'BE2636'),
}

def surface(name, color, metal=.0, rough=.36, glow=0):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    node = m.node_tree.nodes.get('Principled BSDF')
    c = tuple(i/12.92 if i<=.04045 else ((i+.055)/1.055)**2.4
              for i in (b/255 for b in bytes.fromhex(color)))+(1,)
    m.diffuse_color = c
    for socket, value in [('Base Color', c), ('Metallic', metal), ('Roughness', rough),
                          ('Emission Color', c), ('Emission Strength', glow)]:
        node.inputs[socket].default_value = value
    mats.append(m)
    return len(mats)-1

def grid(rows, material, smooth=True):
    rows = list(rows)
    start = len(verts)
    n = len(rows[0])
    for i, row in enumerate(rows):
        verts.extend(row)
        if i:
            for j in range(n-1):
                k = start+i*n+j
                faces.append((k-n,k-n+1,k+1,k))
                styles.append((material,smooth))

def tube(points, radius, material, edge_count=5):
    pts = list(map(Vector, points))
    rows = []
    v = Vector((0,0,1))
    for i, pt in enumerate(pts):
        axis = (pts[min(i+1,len(pts)-1)]-pts[max(0,i-1)]).normalized()
        if abs(v.dot(axis)) > .98:
            v = axis.orthogonal()
        u = axis.cross(v).normalized()
        v = u.cross(axis).normalized()
        rows.append([pt+radius*(cos(a)*u+sin(a)*v) for a in circle(edge_count)])
    grid(rows,material)

def ring(cx,cy,cz,rx,ry,rz,m,n=10):
    grid([[(cx+rx*cos(a)*sin(b),cy+ry*sin(a)*sin(b),cz+rz*cos(b))
          for a in circle(n)] for b in steps(.001,pi-.001,5)],m)

def steps(lo,hi,n):
    return [lo+(hi-lo)*i/n for i in range(n+1)]

def circle(n=32):
    return steps(0,2*pi,n)

def interp(x, pairs):
    for (a,b),(c,d) in zip(pairs,pairs[1:]):
        if x <= c:
            return b+(d-b)*max(0,(x-a)/(c-a))
    return pairs[-1][1]

def civic_fascia(end, shell, length, width, paint, lamp, led, red, amber, chrome, mount, tail):
    """2016 FC sedan. Coordinates follow the bumper, wrapping onto the front and rear wings."""
    front = end < 0
    span = .448 if front else .401

    def at(q,h,depth):
        u = abs(q)
        depth*=.74 if front else .58
        s = -1 if q<0 else 1
        if u <= .904:
            x,y,z = shell(end*length,h,u)
            return (x+end*depth,s*(y+u*u*.17*depth),z)
        k = (u-.904)/.096
        x0,y0,z0 = shell(end*length,h,.904)
        x1,y1,z1 = shell(end*(length-span-.079),h)
        # The lamp tips blend into a side that turns away from the viewer.
        x = x0+(x1-x0)*k
        y = y0+(max(y1,width(length-.40)*1.008)-y0)*(1-(1-k)**6)
        return (x+end*depth*(1-k),s*(y+depth*(.27+.41*k)),z0+(z1-z0)*k)

    def band(stations, mat, d, sign=1):
        rows=[]
        for j,((u,a,b),(v,c,e)) in enumerate(zip(stations,stations[1:])):
            for t in steps(0,1,5 if max(u,v)>.89 else 1+int(abs(u-v)*14))[1 if j else 0:]:
                rows.append([at(sign*(u+(v-u)*t),h,d) for h in steps(a+(c-a)*t,b+(e-b)*t,3)])
        grid(rows,mat)

    def line(stations, mat, radius, d, sign=1):
        pts=[]
        for j,((u,a),(v,b)) in enumerate(zip(stations,stations[1:])):
            for t in steps(0,1,5 if max(u,v)>.89 else 1+int(abs(u-v)*16))[1 if j else 0:]:
                pts.append(at(sign*(u+(v-u)*t),a+(b-a)*t,d))
        tube(pts,radius,mat)

    if front:
        # Broad V-shaped grille and the slender lower cooling slot.
        band([(-.57,.726,.94),(-.32,.51,.944),(0,.477,.944),(.32,.51,.944),(.57,.726,.94)],dark,.012)
        for h,w in [(.54,.344),(.595,.407),(.65,.468),(.704,.51)]:
            line([(-w,h+.018),(0,h),(w,h+.018)],steel,.006,.019)
        band([(-.644,.104,.14),(-.498,.098,.322),(-.42,.097,.362),(.42,.097,.362),
              (.498,.098,.322),(.644,.104,.14)],dark,.013)
        for h in [.144,.202,.26,.317]:
            w=.617-h*.4
            line([(-w,h),(0,h-.012),(w,h)],steel,.006,.028)
        for s in (-1,1):
            # The pre-facelift lamps have an angular chrome brow and a luminous lower blade.
            band([(.414,.623,.883),(.544,.521,.907),(.77,.594,.939),(.903,.695,.964),
                  (.953,.732,.958),(.986,.854,.934),(.997,.883,.89)],dark,.021,s)
            band([(.45,.663,.768),(.561,.568,.802),(.765,.63,.853),(.905,.746,.893),
                  (.953,.80,.902),(.983,.863,.887)],lamp,.033,s)
            for u,h,r in [(.608,.703,.050),(.75,.749,.046),(.87,.798,.031)]:
                x,y,z=at(s*u,h,.045)
                ring(x,y,z,.019,r*1.17,r,steel,14)
                ring(x-.012,y,z,.014,r*.81,r*.76,chrome,14)
                ring(x-.021,y,z,.012,r*.52,r*.53,led,12)
            line([(.438,.69),(.549,.565),(.73,.617),(.878,.704),(.939,.779),(.976,.854)],
                 led,.012,.049,s)
            band([(.958,.818,.877),(.964,.845,.886),(.98,.869,.886)],amber,.046,s)
            band([(0,.708,.949),(.107,.703,.951),(.32,.724,.948),(.492,.767,.934),
                  (.707,.851,.932),(.896,.904,.952),(.971,.929,.946)],chrome,.049,s)
            line([(0,.716),(.106,.708),(.32,.739),(.49,.782),(.709,.866),(.903,.919)],
                 alloy,.007,.055,s)
            # Recessed corner pods, a round fog lamp and the painted diagonal buttress.
            band([(.556,.34,.354),(.598,.243,.399),(.716,.126,.468),(.865,.155,.496),
                  (.893,.192,.493),(.916,.305,.466)],dark,.018,s)
            for h in [.226,.291,.356,.415]:
                line([(.687,h),(.858,h+.032),(.899,h+.048)],steel,.005,.025,s)
            line([(.55,.349),(.667,.153),(.746,.125),(.897,.164),(.916,.284)],paint,.017,.032,s)
            x,y,z = at(s*.778,.323,.042)
            ring(x,y,z,.016,.069,.069,dark,16)
            ring(x-.004,y,z,.017,.052,.052,chrome,16)
            ring(x-.011,y,z,.015,.039,.039,lamp,16)
            ring(x-.018,y,z,.012,.025,.025,led,16)
        mid=.419
    else:
        # Rising trunk lip, inner reflectors and hooked C-shaped rear lamp modules.
        line([(-.927,.932),(-.653,.973),(0,.978),(.653,.973),(.927,.932)],paint,.019,.015)
        line([(-.79,.57),(-.57,.479),(0,.436),(.57,.479),(.79,.57)],steel,.006,.014)
        band([(-.94,.11,.16),(-.779,.06,.22),(-.62,.042,.247),(.62,.042,.247),
              (.779,.06,.22),(.94,.11,.16)],dark,.017)
        for s in (-1,1):
            band([(.301,.78,.801),(.421,.723,.852),(.652,.653,.903),(.84,.555,.961),
                  (.926,.557,.973),(.956,.578,.929),(.985,.734,.802),(.991,.756,.77)],tail,.029,s)
            band([(.371,.716,.737),(.563,.667,.77),(.74,.642,.804),(.877,.636,.818),
                  (.93,.671,.832),(.969,.748,.779)],lamp,.044,s)
            band([(.30,.787,.802),(.42,.767,.843),(.68,.803,.905),(.859,.841,.973),
                  (.918,.85,.968),(.96,.762,.895),(.986,.759,.798)],red,.047,s)
            band([(.489,.655,.669),(.666,.591,.664),(.819,.519,.641),(.924,.517,.635),
                  (.954,.585,.737),(.976,.746,.82)],red,.048,s)
            line([(.364,.811),(.511,.825),(.794,.909),(.899,.919),(.956,.842),(.973,.755),
                  (.949,.603),(.905,.563),(.812,.562),(.642,.626),(.518,.659)],red,.022,.062,s)
            line([(.593,.744),(.793,.742),(.899,.756)],led,.01,.054,s)
            line([(.68,.328),(.812,.321),(.935,.379)],red,.013,.025,s)
            line([(.496,.961),(.52,.767),(.546,.552)],dark,.004,.066,s)
            x,y,z=at(s*.662,.15,.045)
            ring(x,y,z,.033,.085,.044,alloy,12)
            ring(x+.021,y,z,.025,.072,.033,dark,12)
        mid=.578
    # Polished rim and a clean, separately addressable blank badge mount.
    cx=.081 if front else .064
    center=.812 if front else .791
    h=.102 if front else .058
    for r,d,m in [(1,.074,alloy),(.876,.085,mount)]:
        band([(cx*u*r,center-h*t*r,center+h*t*r)
              for u,t in [(-1,.56),(-.83,.94),(0,1),(.83,.94),(1,.56)]],m,d)
    band([(-.237,mid-.103,mid+.103),(.237,mid-.103,mid+.103)],dark,.05)
    band([(-.22,mid-.082,mid+.082),(.22,mid-.082,mid+.082)],alloy,.057)
    line([(-.918,.119),(-.665,.069),(0,.051),(.665,.069),(.918,.119)],dark,.018,.016)


def civic_spokes(polar,rim):
    # Five paired machined faces with contrasting pockets and a pentagonal hub.
    for a in circle(5)[:-1]:
        for branch in [-1,1]:
            for depth,mat in [(-.057,steel),(.0,alloy)]:
                rows=[]
                for r,ofs,half in [(.134,.02,.28),(.237,.082,.217),(.34,.118,.116),
                                   (rim-.11,.198,.087),(rim-.047,.225,.078),(rim-.022,.229,.097)]:
                    w=half*(1.42 if depth else .84)
                    b=a+branch*ofs+.154*r
                    y=depth+.006-.045*r
                    rows.append([polar(r,y-.051,b-w),polar(r,y,b-w),polar(r,y,b+w),polar(r,y-.051,b+w)])
                grid(rows,mat,False)
        ring(*polar(.121,.021,a),.010,.005,.010,dark,6)


def wheel(x,s,civic=False):
    def polar(r,y,a):
        return (x+R*r*cos(a),s*(W+R*y),R*(1+r*sin(a)))
    def lathe(profile,m):
        grid([[polar(r,y,a) for a in circle(36)] for r,y in profile],m)
    rim = .66 if civic else .61 if old or van else .68 if tall else .714
    lathe([(rim-.03,-.63),(.86,-.64),(.951,-.58),(.996,-.50),(1,-.15),
           (.968,-.074),(.90,-.021),(.83,-.019),(rim,-.045),(rim-.03,-.07)], rubber)
    lathe([(.001,-.62),(.98,-.54),(.98,-.22),(.001,-.22)], dark)
    lathe([(.54,-.20),(.55,-.19),(.54,-.18),(.01,-.18)], steel)
    lathe([(rim-.07,-.19),(rim-.07,-.056),(rim-.052,-.02),(rim,-.025),(rim+.012,-.058)], alloy)
    lathe([(.001,.015),(.14,.015),(.18,-.031),(.186,-.13)], alloy)
    lathe([(.001,.024),(.085,.024),(.085,.012)], steel)
    if civic:
        return civic_spokes(polar,rim)
    count = 8 if old else 6 if tall else 5
    for a in circle(count)[:-1]:
        if old:
            arms = [(0,.18)]
        else:
            arms = [(-.162,.076),(.16,.076)]
        for offset, size in arms:
            rows=[]
            for r,y,b,w in [(.13,-.015,0,.242),(.31,-.022,offset*.65,.145),
                            (rim-.04,-.037,offset,size),(rim-.017,-.077,offset,size)]:
                rows.append([polar(r,y-.08,a+b-w),polar(r,y,a+b-w),
                             polar(r,y,a+b+w),polar(r,y-.08,a+b+w)])
            grid(rows,alloy,False)
        ring(*polar(.121,.018,a),.009,.005,.009,dark,6)

def build(name):
    global W,R,old,van,tall,rubber,steel,dark,alloy
    length,W,R,g,B,H,ax,bx,A,C,D,E,paint = cars[name]
    L = length*.5
    old,van,truck,coupe,civic = [name == s for s in ('cultus-2007','van','pickup','coupe','civic-x')]
    tall = truck or name=='suv'
    P = surface('Paint',paint,.39,.215)
    glass = surface('Smoked glass','192D3A',.38,.145)
    dark = surface('Grille','0D1219',.15,.38)
    rubber = surface('Rubber','212329',.015,.65)
    steel = surface('Graphite','414852',.6,.34)
    alloy = surface('Machined aluminium','D3D9E0',.74,.205)
    lens = surface('Reflector','81A4BB',.56,.18)
    led = surface('Daylight','D9F4FF',.15,.20,.82)
    red = surface('Tail','E41223',.35,.23,.19)
    amber = surface('Indicator','FF8E13',.26,.27,.12)
    if civic:
        chrome=surface('Chrome wing','B6C3CC',.88,.145)
        mount=surface('Badge mount','08101A',.32,.20)
        tail=surface('Tail surround','790820',.35,.21)
    roundness = .186 if civic else .07 if old or van else .11 if tall else .154
    drop = .143 if old else .119 if tall else .184
    def belt(x):
        if old:
            return interp(x,[(-L,.694),(-1.75,.745),(ax,.829),(A,.856),(0,.846),(bx,.873),(E,.922),(L,.919)])
        if civic:
            return interp(x,[(-L,.728),(-2.08,.805),(-1.755,.874),(ax,.910),(A,.915),
                             (-.6,.897),(0,.912),(.8,.94),(bx,.966),(E,1.033),(2.19,1.066),(L,1.032)])
        return interp(x,[(-L,B-drop),(ax-.27,B-.082),(ax,B-.055),(max(A+.18,ax+.07),B-.028),
                         (0,B),(bx,B+.036),(L-.32,B+.037),(L,B+.012)])
    def shift(x):
        return max(0,1-(L-abs(x))/min(.39,L+A if x<0 else L-E))**2
    def width(x):
        return W-.047*shift(x)+.011*sum(max(0,1-abs(x-j)/.66) for j in (ax,bx))
    profile = [(0,.76),(.025,.906),(.08,.954),(.15,.973),(.26,.978),
               (.32,.981),(.55,.997),(.68,.998),(.76,1),(.785,.995),(.89,.982),
               (.94,.966),(.985,.916),(1,.825)]
    if old:
        profile=[(0,.845),(.05,.946),(.083,.969),(.139,.966),(.299,.982),(.351,.994),
                 (.383,.983),(.53,.992),(.758,.995),(.79,1),(.817,.992),(.958,.95),(.994,.89),(1,.825)]
    if civic:
        profile=[(0,.826),(.023,.927),(.083,.945),(.105,.977),(.133,.989),(.155,.976),
                 (.207,.964),(.23,.959),(.267,.964),(.565,.992),(.78,1),(.806,.992),
                 (.844,.988),(.883,1),(.899,1.001),(.918,.987),(.957,.951),(.989,.879),(1,.825)]
    def shell(x,t,u=None):
        z = g+t*(belt(x)-g)
        u = interp(t,profile) if u is None else u
        taper=.051*(t-.56)**2*4
        if civic:
            taper += interp(t,[(0,.014),(.21,.041),(.45,.006),(.56,.0),(.94,.043),(1,.057)])
        return (x-(1 if x>0 else -1)*shift(x)*(roundness*abs(u)**3+taper),width(x)*u,z)
    arch = R+(.044 if civic else .056)
    xs = set(steps(-L,L,35)+[ax,bx,A,E,0])
    for j in (ax,bx):
        xs.update(j+arch*cos(a) for a in steps(0,pi,20))
    xs = sorted(xs)
    for s in [-1,1]:
        rows=[]
        for x in xs:
            dx = min(abs(x-j) for j in (ax,bx))
            floor = R+sqrt(max(0,arch**2-dx**2)) if dx<arch-.0001 else g
            t0 = (floor-g)/(belt(x)-g)
            row=[]
            for t,u in profile:
                h = max(t0+.022*t,t)
                offset = interp(t0,[(0,0),(.05,.008),(.70,.016)])*max(0,min(1,(1-h)*3))
                px,y,z = shell(x,h)
                row.append((px,s*(y+offset),z))
            row = [(row[0][0],s*(abs(row[0][1])-.20),row[0][2])]+row
            rows.append(row)
        grid(rows,P)
        grid([[row[0],(row[0][0],0,row[0][2])] for row in rows],dark)
        for j in (ax,bx):
            wheel(j,s,civic)
            arc = [(j-arch,g)]+[(j+arch*cos(a),R+arch*sin(a)) for a in steps(pi,0,24)]+[(j+arch,g)]
            grid([[(x,s*(width(x)+.01-d),z) for d in [0,.24]] for x,z in arc],dark)
            tube([(x,s*(width(x)+.006-.046*max(0,(R-z)/(R-g))),z) for x,z in arc],
                 .023 if tall else .010,dark if tall else P)
        for end in [-1,1]:
            grid([[(xx,s*y,z) for xx,y,z in [shell(end*L,t,q*u) for q in steps(0,1,14)]]
                  for t,u in profile],P)
        for start,stop in [(ax+arch+.018,bx-arch-.018)]:
            tube([(x,s*(W-.031),g+.061) for x in steps(start,stop,8)],.037,dark if tall else P)
            tube([(x,s*(W-.004),g+.080) for x in steps(start,stop,8)],.008,alloy if tall else steel)
        if old:
            for a,b in [(-L+.103,ax-arch-.02),(ax+arch+.017,bx-arch-.018),(bx+arch+.011,L-.08)]:
                grid([[(x,s*(width(x)*.989+d),.412+.009*x+z) for d,z in
                       [(0,-.028),(.011,-.019),(.014,.021),(0,.029)]] for x in steps(a,b,10)],dark)
            tube([(-L+.078,s*.727,.39),(-L+.094,s*.749,.394),(-L+.162,s*.782,.395)],.026,dark)
            tube([(L-.075,s*.733,.425),(L-.092,s*.755,.429),(L-.152,s*.779,.427)],.026,dark)
            ring(ax+.202,s*(W+.013),.742,.043,.014,.019,amber)
            tube([(x,s*width(x),g+.794*(belt(x)-g)) for x in steps(-1.76,1.733,21)],.004,steel)
        if van:
            tube([(x,s*width(x),g+.38*(belt(x)-g)) for x in steps(ax+arch,bx-arch,8)],.031,dark)
    def deck(x,u):
        px,y,z = shell(x,1,.825*u)
        crease = 0
        if civic and x < A:
            f=(x+L)/(A+L)
            crease=interp(abs(u),[(0,0),(.466+.20*f,-.013),(.614+.2*f,.023),(.926,.007),(1,0)])
            crease*=sin(pi*f)
        return (px,y,z+.046*(1-u*u)*min(1,(L-abs(x))/.135)+crease)
    for start,stop in [(-L,A),(E,L)]:
        grid([[deck(x,u) for u in steps(-1,1,10)] for x in steps(start,stop,11)],
             dark if truck and start==E else P)
    for s in [-1,1]:
        tube([deck(x,s*(.57+.20*(x+L)/(A+L))) for x in steps(-L+.10,A-.02,12)],.006,P)
    # Canopy. Curved roof and glazing share the same belt and shoulder.
    slope = [(A,0),(A+.11*(C-A),.108),(C-.28*(C-A),.826),(C-.10*(C-A),.959),
             (C,.991),((C+D)/2,1),(D,.977),(D+.15*(E-D),.929),(D+.73*(E-D),.32),(E,0)]
    if old:
        slope=[(A,0),(-.399,.826),(C,.979),(.343,1),(.976,.983),(D,.956),
               (D+.066,.918),(E-.066,.151),(E,0)]
    if civic:
        slope=[(A,0),(-1.08,.237),(-.633,.672),(-.474,.828),(C,.945),(-.093,.989),
               (.194,1),(D,.934),(.823,.806),(1.25,.538),(1.68,.23),(E,0)]
    def height(x):
        return interp(x,slope)
    def side(x,h,s,extra=0):
        return (x,s*(.825*width(x)-(.13 if not van else .091)*h+.038*sin(pi*h)+extra),
                belt(x)+(H-.046-belt(x))*h)
    def top(x,u):
        _,y,z = side(x,height(x),1)
        return (x,y*u,z+.046*(1-u*u))
    for start,stop,mat in [(A,A+.054,P),(A+.054,C-.07,glass),(C-.07,D+.07,P),
                           (D+.07,E-.056,glass),(E-.056,E,P)]:
        if stop>start:
            grid([[top(x,u) for u in steps(-1,1,12)] for x in steps(start,stop,9)],mat)
    if old:
        for s in [-1,1]:
            tube([top(x,s*.979) for x in steps(C-.049,D+.064,15)],.008,dark)
            tube([deck(x,s*(.753+.116*(x+L)/(A+L))) for x in steps(-L+.085,A,18)],.004,steel)
        tube([(x,y,z+.011) for x,y,z in [top(E-.097-.055*t,.76*t) for t in steps(0,1,10)]],.012,dark)
        ring(*top(E-.096,0),.024,.018,.024,dark)
    if civic:
        for s in [-1,1]:
            tube([top(x,.97*s) for x in steps(C-.08,D+.10,24)],.005,steel)
            tube([deck(x,s*(.805+.117*(x+L)/(A+L))) for x in steps(-L+.035,A-.005,16)],.0034,steel)
        grid([[tuple(v+(i==2)*.004 for i,v in enumerate(top(x,u))) for u in steps(-.75,.75,8)]
              for x in steps(C+.05,C+.49,6)],glass)
    post = A+(E-A)*(.50 if truck else .475 if civic else .45)
    for s in [-1,1]:
        xvals = steps(A,E,41)
        grid([[side(x,height(x)*t,s) for t in steps(0,1,6)] for x in xvals],P)
        # The glass sits in a recessed dark gasket, interrupted by body pillars.
        def line(x):
            if civic:
                return interp(x,[(A,.033),(.8,.039),(1.18,.071),(1.475,.117),(1.585,.174),(E,.21)])
            return .032+.074*((x-A)/(E-A))**3
        for j,(start,stop) in enumerate([(A+.126,E-(.23 if tall or van else .29 if old else .348 if civic else .34))]):
            gx=steps(start,stop,36)
            def glasspoint(x,t,depth=.006):
                h=line(x)+(max(line(x)+.006,height(x)-.099)-line(x))*t
                return side(x,h,s,depth)
            grid([[glasspoint(x,t) for t in steps(0,1,6)] for x in gx],glass)
            for t in [0,1]:
                tube([glasspoint(x,t,.008) for x in gx],.011,dark if t or old else alloy)
            for x in [start,stop]:
                tube([glasspoint(x,t,.008) for t in steps(0,1,10)],.013,dark)
            if old:
                grid([[glasspoint(1.064+.061*t+d,t,.017) for d in [-.017,.017]]
                      for t in steps(0,1,10)],dark)
                tube([glasspoint(x,0,.017) for x in gx],.016,dark)
            if civic:
                for t in [0,1]:
                    tube([glasspoint(x,t,.016) for x in gx],.009,alloy)
                # The narrow fixed rear light has an angled post and a bright lower sill.
                for x0,x1,w,mat in [(1.191,1.058,.038,dark),(1.161,1.041,.006,steel),
                                    (-1.0,-.941,.016,dark)]:
                    grid([[glasspoint(x0+t*(x1-x0)+v*w,t,.022) for v in [-1,1]]
                          for t in steps(0,1,10)],mat)
                tube([glasspoint(1.185-.12*t,t,.027) for t in steps(0,1,10)],.007,steel)
            for x in ([] if coupe else [post]+([bx-.12] if (tall and not truck) or van or name=='wagon' else [])):
                grid([[glasspoint(x+dx+.054*t,t,.016) for dx in [-.061,.061]]
                     for t in steps(0,1,10)],dark)
        front_seam=max(A+.20,ax+arch+.024)
        for x,d in [(front_seam,-.01),(post,0)]+([] if coupe else [(min(E-.35,bx-.091),-.29)]):
            linepts=[]
            for h in steps(1,.096,27):
                xx=x+d*(1-h)**1.55
                if civic and d==-.29:
                    xx=interp(h,[(0,.821),(.44,.875),(.614,1.018),(.827,1.163),(.938,1.202),(1,1.191)])
                if abs(xx-bx)<arch and g+h*(belt(xx)-g)<R+sqrt(max(0,arch**2-(xx-bx)**2))+.021:
                    break
                px,y,z=shell(xx,h)
                lip=.012*min(1,(1-h)*3) if abs(xx-bx)<arch else 0
                linepts.append((px,s*(y+.004+lip),z))
            if len(linepts)>1:
                tube(linepts,.0052,dark,5)
            if x>front_seam+.1:
                y = s*width(x-.146)*.996
                z = g+.82*(belt(x-.146)-g)
                if old:
                    grid([[(x-.142+d,y+s*.009,z+v) for v in [-.031,.028]]
                          for d in [-.076,.076]],dark)
                    tube([(x-.14+d,y+s*.022,z+.008) for d in [-.061,.061]],.012,steel)
                    continue
                ring(x-.146,y,z,.094,.017,.026,steel)
                ring(x-.146,y+s*.013,z+.006,.088,.019,.016,alloy if old or tall or civic else P)
        if civic:
            # Sculpted sills and the shoulder line continue to the upper edge of the tail light.
            grid([[(u,s*(width(u)*y),g+(belt(u)-g)*(t+.054*(u+.86)/1.77))
                   for y,t in [(.956,.09),(.971,.109),(.975,.146),(.954,.155)]]
                  for u in steps(-.903,.868,22)],P)
            tube([(x,s*(width(x)*1.004),g+.891*(belt(x)-g)) for x in steps(-1.864,1.856,48)],.006,P)
            if s<0:
                tube([(1.58+.076*cos(a),s*(width(1.58+.076*cos(a))*1.007),.766+.073*sin(a))
                      for a in circle(20)],.004,steel)
            # A wide black sail visibly joins the body-coloured mirror to the A pillar.
            mx,mz=-.939,.962
            grid([[side(x,h,s,.021) for h in [0,.035+(x+1.13)*.698]] for x in steps(-1.128,-.91,10)],dark)
            tube([(mx+.025,s*.701,mz-.05),(mx+.012,s*.804,mz-.028),
                  (mx,s*.899,mz+.037),(mx,s*.951,mz+.047)],.039,dark)
            ring(mx,s*.956,mz+.069,.092,.116,.066,dark,16)
            ring(mx-.006,s*.956,mz+.091,.091,.118,.059,P,16)
            ring(mx+.071,s*.956,mz+.073,.018,.093,.039,alloy,14)
            tube([(mx-.088+.04*t*t,s*(.943+.109*t),mz+.07+.009*t) for t in steps(-.5,1,10)],.007,led)
            continue
        if old:
            mx,mz=-.701,.946
            grid([[side(x,h,s,.025) for h in [0,.039+(x+.82)*.886]] for x in steps(-.818,-.641,8)],dark)
            tube([(mx,.635*s,mz-.051),(mx,.755*s,mz-.036),(mx,.839*s,mz-.04)],.028,dark)
            ring(mx,.866*s,mz,.078,.105,.072,dark,14)
            ring(mx+.051,.877*s,mz,.021,.078,.047,alloy,14)
            continue
        mx=A+.285
        mz=belt(mx)+.067
        tube([(mx+.025,s*(W-.159),mz),(mx-.015,s*(W+.032),mz+.035)],.034,dark)
        ring(mx,s*(W+.089),mz+.06,.093,.124,.066,dark)
        ring(mx-.01,s*(W+.089),mz+.078,.092,.125,.059,dark if old else P)
        ring(mx+.068,s*(W+.088),mz+.072,.022,.097,.042,alloy)
        if tall and not truck or name=='wagon':
            tube([top(x,s*.823) for x in steps(C,D,20)],.027,dark)
            tube([(x,y,z+.03) for x,y,z in [top(x,s*.823) for x in steps(C,D,20)]],.016,alloy)
    # Project lamps and intake trim onto the radiused nose and tail.
    for end in [-1,1]:
        if civic:
            civic_fascia(end,shell,L,width,P,lens,led,red,amber,chrome,mount,tail)
            continue
        def fascia(u,t,d=.011):
            x,y,z = shell(end*L,t,u)
            # Return lamp tips onto the outer wings.
            if abs(u)>.925:
                f=(abs(u)-.925)/.075
                x-=end*.29*f
                y=(1 if u>0 else -1)*(.925*width(L)+f*(width(L-.30)*1.009-.925*width(L)))
                z+=f*.072
            return (x+end*d,y,z)
        def patch(points,m,d=.011):
            # Each station stores a horizontal coordinate and vertical limits.
            rows=[]
            for idx,((u,a,b),(v,c,e)) in enumerate(zip(points,points[1:])):
                for t in steps(0,1,1+int(abs(u-v)*9))[1 if idx else 0:]:
                    rows.append([fascia(u+(v-u)*t,h,d)
                                 for h in steps(a+(c-a)*t,b+(e-b)*t,3)])
            grid(rows,m)
        def strip(points,m,r=.012,d=.018):
            pos=[]
            for idx,((u,a),(v,b)) in enumerate(zip(points,points[1:])):
                for t in steps(0,1,1+int(abs(u-v)*16))[1 if idx else 0:]:
                    pos.append(fascia(u+(v-u)*t,a+(b-a)*t,d))
            tube(pos,r,m)
        if old and end>0:
            patch([(-.96,.304,.392),(-.79,.299,.405),(.79,.299,.405),(.96,.304,.392)],dark,.023)
            patch([(-.548,.513,.838),(.548,.513,.838)],steel,.015)
            strip([(-.49,.815),(.49,.815)],dark,.017,.025)
            for s in [-1,1]:
                patch([(s*.534,.505,.864),(s*.886,.522,.888),(s*.977,.565,.869)],dark,.027)
                patch([(s*.551,.525,.845),(s*.917,.535,.86),(s*.985,.575,.824)],red,.034)
                patch([(s*.559,.715,.833),(s*.697,.716,.838)],lens,.041)
                patch([(s*.729,.717,.838),(s*.949,.727,.836)],amber,.045)
            patch([(-.257,.54,.746),(.257,.54,.746)],dark,.036)
            patch([(-.238,.556,.734),(.238,.556,.734)],alloy,.047)
            continue
        if end<0:
            if old:
                patch([(-.391,.619,.923),(-.331,.584,.913),(.331,.584,.913),(.391,.619,.923)],dark)
                for t in [.647,.723,.801,.875]:
                    strip([(-.357,t),(.357,t)],steel,.009)
                strip([(-.396,.921),(-.338,.599),(.338,.599),(.396,.921)],alloy,.009,.026)
                ring(-L-.021,0,.558,.017,.043,.045,alloy)
                ring(-L-.029,0,.558,.015,.036,.038,dark)
                patch([(-.961,.376,.503),(-.815,.363,.52),(.815,.363,.52),(.961,.376,.503)],dark,.026)
                patch([(-.637,.124,.263),(-.532,.092,.296),(.532,.092,.296),(.637,.124,.263)],dark,.025)
                for t in [.155,.23]:
                    strip([(-.582,t),(.582,t)],steel,.009,.031)
            elif tall:
                patch([(-.61,.49,.923),(-.5,.35,.92),(.5,.35,.92),(.61,.49,.923)],dark)
                for t in [.45,.533,.616,.699,.782,.865]:
                    strip([(-.5,t),(.5,t)],steel,.016)
                strip([(-.604,.92),(-.594,.53),(-.48,.38),(.48,.38),(.594,.53),(.604,.92)],alloy,.019)
                patch([(-.77,.14,.26),(-.59,.092,.309),(.59,.092,.309),(.77,.14,.26)],dark)
            else:
                patch([(-.615,.742,.898),(-.382,.509,.899),(.382,.509,.899),(.615,.742,.898)],dark)
                for t in [.568,.62,.676,.732]:
                    strip([(-.37,t),(.37,t)],steel,.006)
                strip([(-.66,.874),(-.36,.846),(0,.81),(.36,.846),(.66,.874)],alloy,.014,.031)
                patch([(-.61,.15,.20),(-.415,.14,.41),(.415,.14,.41),(.61,.15,.20)],dark)
                for t in [.174,.247,.32]:
                    strip([(-.45,t),(.45,t)],steel,.006)
            for s in [-1,1]:
                def mpatch(coords,m,d):
                    patch([(s*u,a,b) for u,a,b in coords],m,d)
                def mstrip(coords,m,r,d):
                    strip([(s*u,t) for u,t in coords],m,r,d)
                if old:
                    mpatch([(.389,.617,.924),(.862,.617,.941),(.946,.671,.919)],dark,.022)
                    mpatch([(.417,.636,.903),(.79,.64,.922)],lens,.029)
                    mpatch([(.805,.642,.917),(.929,.656,.911),(.954,.689,.905)],alloy,.033)
                    mpatch([(.834,.691,.757),(.936,.726,.792)],amber,.039)
                    for u in [.519,.687]:
                        x,y,z=fascia(s*u,.777,.031)
                        ring(x,y,z,.018,.066,.056,alloy,14)
                        ring(x-.013,y,z,.012,.046,.042,led,14)
                    for u in steps(.441,.784,9):
                        mstrip([(u,.641),(u,.89)],alloy,.003,.051)
                    mpatch([(.71,.166,.291),(.878,.166,.291)],steel,.029)
                    mpatch([(.728,.187,.274),(.862,.187,.274)],amber,.033)
                else:
                    low = .566 if tall else .651
                    mpatch([(.464,low+.05,.839),(.68,low,.895),(.88,low+.042,.928),
                            (.947,.736,.929),(.991,.808,.862)],dark,.025)
                    mpatch([(.54,low+.078,.806),(.72,low+.044,.857),(.875,low+.077,.888),
                            (.94,.80,.896)],lens,.032)
                    mstrip([(.495,low+.069),(.68,low+.032),(.889,low+.079),(.941,.799),
                            (.976,.824)],led,.013,.046)
                    for u in [.64,.738,.831]:
                        x,y,z = fascia(s*u,.798 if not tall else .744,.043)
                        ring(x,y,z,.021,.041,.043,steel)
                        ring(x-.016,y,z,.013,.022,.021,led)
                    mpatch([(.633,.172,.285),(.72,.158,.423),(.88,.212,.454),
                            (.933,.275,.474)],dark,.018)
                    mstrip([(.71,.229),(.864,.27),(.914,.395)],steel,.015,.039)
                    mstrip([(.753,.289),(.855,.323)],led,.011,.041)
        else:
            patch([(-.92,.119,.20),(-.72,.065,.229),(.72,.065,.229),(.92,.119,.20)],dark,.016)
            strip([(-.851,.457),(-.57,.435),(.57,.435),(.851,.457)],steel,.008)
            for s in [-1,1]:
                if tall or van:
                    patch([(s*.687,.49,.91),(s*.90,.465,.969),(s*.977,.582,.936)],red,.022)
                    strip([(s*.705,.684),(s*.941,.684)],led,.025,.035)
                else:
                    patch([(s*.378,.793,.883),(s*.801,.671,.932),
                           (s*.955,.648,.918),(s*.985,.871,.912)],dark,.022)
                    strip([(s*.376,.827),(s*.811,.89),(s*.945,.873),
                           (s*.963,.719),(s*.843,.624),(s*.63,.626)],red,.027,.041)
                    strip([(s*.646,.785),(s*.874,.78)],lens,.011,.04)
                strip([(s*.673,.31),(s*.888,.325)],red,.011,.026)
        mid=.413 if old else .417 if end<0 else .55
        patch([(-.227,mid-.093,mid+.094),(.227,mid-.093,mid+.094)],dark,.046)
        patch([(-.209,mid-.069,mid+.069),(.209,mid-.069,mid+.069)],alloy,.052)
        strip([(-.94,.11),(-.67,.066),(0,.059),(.67,.066),(.94,.11)],dark,.026,.01)
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(verts,[],faces)
    for mat in mats:
        mesh.materials.append(mat)
    for f,(m,smooth) in zip(mesh.polygons,styles):
        f.material_index=m
        f.use_smooth=smooth
    bm=bmesh.new()
    bm.from_mesh(mesh)
    bmesh.ops.recalc_face_normals(bm,faces=list(bm.faces))
    bm.to_mesh(mesh)
    bm.free()
    mesh.update()
    obj=bpy.data.objects.new(name,mesh)
    bpy.context.collection.objects.link(obj)
    obj.select_set(True)
    bpy.context.view_layer.objects.active=obj
    bpy.ops.export_scene.gltf(filepath=str(OUT / (name+'.glb')),export_format='GLB',
                              use_selection=True,export_texcoords=False,export_yup=True)
    return H,length

def poster(name,h,length):
    sc=bpy.context.scene
    sc.render.engine='CYCLES'
    sc.cycles.samples=int(os.getenv('VELOX_SAMPLES','40'))
    sc.cycles.use_denoising=False
    sc.cycles.max_bounces=2
    sc.cycles.diffuse_bounces=0
    sc.cycles.glossy_bounces=1
    sc.use_nodes=True
    nt=sc.node_tree
    smooth=nt.nodes.new('CompositorNodeBilateralblur')
    smooth.sigma_space=1.55
    smooth.sigma_color=.23
    nt.links.new(nt.nodes['Render Layers'].outputs['Image'],smooth.inputs['Image'])
    nt.links.new(nt.nodes['Render Layers'].outputs['Image'],smooth.inputs['Determinator'])
    alpha=nt.nodes.new('CompositorNodeSetAlpha')
    alpha.mode='REPLACE_ALPHA'
    nt.links.new(smooth.outputs[0],alpha.inputs['Image'])
    nt.links.new(nt.nodes['Render Layers'].outputs['Alpha'],alpha.inputs['Alpha'])
    nt.links.new(alpha.outputs[0],nt.nodes['Composite'].inputs['Image'])
    sc.render.film_transparent=True
    sc.render.image_settings.file_format='WEBP'
    sc.render.image_settings.quality=92
    sc.render.image_settings.color_mode='RGBA'
    sc.render.resolution_x=int(os.getenv('VELOX_WIDTH','920'))
    sc.render.resolution_y=round(sc.render.resolution_x*.59)
    sc.render.resolution_percentage=100
    sc.view_settings.view_transform='AgX'
    sc.view_settings.look='AgX - Medium High Contrast'
    sc.world=bpy.data.worlds.new('Studio')
    sc.world.use_nodes=True
    nt=sc.world.node_tree
    env=nt.nodes.new('ShaderNodeTexEnvironment')
    env.image=bpy.data.images.load(next(l.path for l in bpy.context.preferences.studio_lights if l.name=='studio.exr'))
    if name in ('civic-x','cultus-2007'):
        mapping=nt.nodes.new('ShaderNodeMapping')
        mapping.inputs['Rotation'].default_value[2]=.71
        nt.links.new(nt.nodes.new('ShaderNodeTexCoord').outputs['Generated'],mapping.inputs['Vector'])
        nt.links.new(mapping.outputs['Vector'],env.inputs['Vector'])
    nt.links.new(env.outputs['Color'],nt.nodes['Background'].inputs['Color'])
    nt.nodes['Background'].inputs['Strength'].default_value=.89
    for xyz,power,size,color in [((-1,-4,5),375,4,(.88,.94,1)),((1,3,4),510,4,(1,.98,.94)),
                                  ((-4,-.9,2),100,2,(1,.94,.89)),((3,-2,3),160,3,(.79,.9,1))]:
        bpy.ops.object.light_add(type='AREA',location=xyz)
        light=bpy.context.object
        light.visible_glossy=xyz[0]>1.5
        light.data.energy=power
        light.data.color=color
        light.data.shape='RECTANGLE'
        light.data.size=size
        light.data.size_y=1.14
        light.rotation_euler=(Vector((0,0,.58))-light.location).to_track_quat('-Z','Y').to_euler()
    bpy.ops.object.camera_add()
    cam=bpy.context.object
    sc.camera=cam
    theta=radians(float(os.getenv('VELOX_ANGLE','41' if name=='civic-x' else '34')))
    el=radians(11 if name=='civic-x' else 14)
    target=Vector((-.10,0,h*.463))
    cam.location=target+Vector((-sin(theta)*cos(el),-cos(theta)*cos(el),sin(el)))*length*2.91
    cam.rotation_euler=(target-cam.location).to_track_quat('-Z','Y').to_euler()
    cam.data.lens=88
    sc.render.filepath=str(OUT / (name+'.webp'))
    bpy.ops.render.render(write_still=True)

for name in (sys.argv[sys.argv.index('--')+1:] if '--' in sys.argv else ('civic-x','cultus-2007')):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    verts,faces,styles,mats=[],[],[],[]
    poster(name,*build(name))
