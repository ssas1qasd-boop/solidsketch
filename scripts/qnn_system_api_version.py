import sys,struct,subprocess,re
f=sys.argv[1]; data=open(f,'rb').read()
# sections: vaddr -> file offset map via program headers
ph=subprocess.run(['readelf','-lW',f],capture_output=True,text=True).stdout
loads=[]
for l in ph.splitlines():
    p=l.split()
    if p and p[0]=='LOAD': loads.append((int(p[2],16),int(p[1],16),int(p[4],16)))  # vaddr, offset, filesz
def v2o(v):
    for va,off,sz in loads:
        if va<=v<va+sz: return v-va+off
# candidate provider-name strings
names=[m for m in re.finditer(rb'[A-Z_]*SYSTEM[A-Z_]*\x00',data)]
rel=subprocess.run(['readelf','-rW',f],capture_output=True,text=True).stdout
relocs={}
for l in rel.splitlines():
    p=l.split()
    if len(p)>=4 and 'RELATIVE' in l:
        try: relocs[int(p[-1],16)]=int(p[0],16)
        except: pass
for m in names:
    s=m.group()[:-1].decode()
    # vaddr of string
    off=m.start()
    va=None
    for v,o,sz in loads:
        if o<=off<o+sz: va=off-o+v
    if va in relocs:
        ro=v2o(relocs[va])
        maj,mn,pa=struct.unpack_from('<III',data,ro+8)
        bid=struct.unpack_from('<I',data,ro-8)[0]
        print(f"{f.split('/')[-1]}: provider {s} systemApiVersion {maj}.{mn}.{pa}")
