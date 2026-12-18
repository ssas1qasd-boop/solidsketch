#!/usr/bin/env python3
"""Gemma 4 token table for the app (owner 2026-12-18 "measure with the real thing"): the NORMAL pieces of the official
tokenizer_gemma4.model in id order (their BPE scores fall by one per id, so the order is the merge priority) and the
USER_DEFINED pieces (matched whole, one token each). Format, gzipped: b"G4T1", varint n, n x (varint len, utf-8),
varint m, m x (varint len, utf-8). Usage: tools/ai_gemma_tokens.py <tokenizer_gemma4.model> <out.bin.gz>
Source: https://storage.googleapis.com/gemma-data/tokenizers/tokenizer_gemma4.model (sha256 9f318ac4dc02f8580e3f65ff0b37286e7c3d1e5d664737bb2c8ca812b5453162).
The app reads it in AiTokens.kt. No protobuf package needed (the model file is read by hand)."""
import gzip, struct, sys

def varint(b,i):
    r=s=0
    while True:
        c=b[i]; i+=1; r|=(c&127)<<s; s+=7
        if c<128: return r,i
def fields(b):
    i=0; out=[]
    while i<len(b):
        k,i=varint(b,i); f,w=k>>3,k&7
        if w==0: v,i=varint(b,i)
        elif w==1: v=b[i:i+8]; i+=8
        elif w==5: v=b[i:i+4]; i+=4
        elif w==2: n,i=varint(b,i); v=b[i:i+n]; i+=n
        else: raise Exception(w)
        out.append((f,w,v))
    return out
def load(path):
    b=open(path,"rb").read(); pieces=[]; ts={}; ns={}
    for f,w,v in fields(b):
        if f==1:
            d={ff:vv for ff,ww,vv in fields(v)}
            pieces.append((d[1].decode(), struct.unpack("<f",d[2])[0] if 2 in d else 0.0, d.get(3,1)))
        elif f==2: ts={ff:vv for ff,ww,vv in fields(v)}
        elif f==3: ns={ff:vv for ff,ww,vv in fields(v)}
    return pieces,ts,ns

if __name__ == "__main__":
    def v(n):
        o=bytearray()
        while True:
            b=n&127; n>>=7
            o.append(b|(128 if n else 0))
            if not n: return bytes(o)
    P,ts,ns=load(sys.argv[1])
    norm=[(i,s,sc) for i,(s,sc,t) in enumerate(P) if t==1]
    assert all(norm[k][2]>norm[k+1][2] for k in range(len(norm)-1)), "scores not falling by id"
    user=[s for s,sc,t in P if t==4]
    out=bytearray(b"G4T1")+v(len(norm))
    for _,s,_ in norm: b=s.encode(); out+=v(len(b))+b
    out+=v(len(user))
    for s in user: b=s.encode(); out+=v(len(b))+b
    open(sys.argv[2],"wb").write(gzip.compress(bytes(out),9,mtime=0))
    print(len(norm),len(user),len(out))
