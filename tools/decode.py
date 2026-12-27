"""Decode ATT (Bluetooth LE) traffic from a btsnoop log. Usage: decode.py log.zip|btsnoop [HH:MM:SS HH:MM:SS]"""
import sys, struct, zipfile, datetime as D
def load(p):
    if p.endswith('.zip'):
        z=zipfile.ZipFile(p); n=[i for i in z.namelist() if 'btsnoop_hci.log' in i]
        return [z.read(i) for i in sorted(n, reverse=True)]   # .last first
    return [open(p,'rb').read()]
def records(b):
    assert b[:8]==b'btsnoop\0'; o=16
    while o+24<=len(b):
        ol,il,fl,dr,ts=struct.unpack('>IIIIq',b[o:o+24]); o+=24
        yield D.datetime.fromtimestamp((ts-0x00dcddb30f2f8000)/1e6),fl&1,b[o:o+il],ol>il; o+=il
def uuid(b): return b[::-1].hex() if len(b)==16 else '%04x'%struct.unpack('<H',b)[0]
PRIVATE={0xb0,0xb2,0xc0}   # notifications, calls, contacts
def show(v):
    h=v.hex(' ')
    if len(v)>5 and v[0]==1 and v[1] in PRIVATE: return v[:5].hex(' ')+f' <{len(v)-5} bytes hidden>'
    return h
def att(files):
    buf={}
    for b in files:
        for t,rx,p,trunc in records(b):
            if not p: continue
            if p[0]==4 and len(p)>4:
                if p[1]==5 and len(p)>=7: yield t,rx,struct.unpack('<H',p[4:6])[0]&0xfff,'DISCONNECT',b'%02x'%p[6]
                if p[1]==0x3e and p[3] in (1,0x0a,0x29) and len(p)>=15: yield t,rx,struct.unpack('<H',p[5:7])[0]&0xfff,'CONNECT',p[9:15][::-1]
                continue
            if p[0]!=2 or len(p)<5: continue
            hf,ln=struct.unpack('<HH',p[1:5]); h=hf&0xfff; pb=hf>>12&3; d=p[5:5+ln]; k=(h,rx)
            if pb!=1: buf[k]=d
            else: buf[k]=buf.get(k,b'')+d
            d=buf[k]
            if len(d)>=4 and len(d)-4>=struct.unpack('<H',d[:2])[0]:
                buf.pop(k)
                if d[2:4]==b'\4\0' and len(d)>4: yield t,rx,h,'ATT',d[4:]
OPS={0x12:'WRITE_REQ',0x52:'WRITE_CMD',0x1b:'NOTIFY',0x1d:'INDICATE',0x0b:'READ_RSP',0x0a:'READ_REQ',0x01:'ERROR'}
def main():
    a=sys.argv; lo,hi=(a[2],a[3]) if len(a)>3 else ('00:00:00','99'); names={}; lastread={}
    for t,rx,h,k,d in att(load(a[1])):
        ts=t.strftime('%H:%M:%S.%f')[:-3]; vis=lo<=ts<=hi; dr='watch->phone' if rx else 'phone->watch'
        if k!='ATT':
            if vis: print(ts,f'conn{h:03x}',k,'..:'+d.hex(':')[-5:] if k=='CONNECT' else d.decode())
            continue
        op=d[0]
        if op==9:   # read by type rsp (characteristics)
            n=d[1]
            if n in (7,21):
                for i in range(2,len(d)-n+1,n):
                    vh=struct.unpack('<H',d[i+3:i+5])[0]; names[h,vh]=uuid(d[i+5:i+n]); 
                    if vis: print(ts,f'conn{h:03x} char {vh:04x} = {names[h,vh]} props {d[i+2]:02x}')
        elif op==0x11:
            n=d[1]
            for i in range(2,len(d)-n+1,n):
                if vis: print(ts,f'conn{h:03x} service {struct.unpack("<HH",d[i:i+4])} = {uuid(d[i+4:i+n])}')
        elif op in OPS and vis:
            if op==0x0b: vh=lastread.get(h,0); v=d[1:]
            elif op==1: vh=struct.unpack('<H',d[2:4])[0]; v=d[1:2]+d[4:5]
            else: vh=struct.unpack('<H',d[1:3])[0]; v=d[3:]
            if op==0x0a: lastread[h]=vh
            print(ts,f'conn{h:03x}',dr,f'{OPS[op]:9}',f'{vh:04x}({names.get((h,vh),"?")})',show(v))
        elif op==0x0a: lastread[h]=struct.unpack('<H',d[1:3])[0]
if __name__=='__main__': main()
