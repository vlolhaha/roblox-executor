#!/usr/bin/env python3
# sym.py - tra RTTI/vtable từ bảng relocation APS2 đã giải mã
# Dùng: python3 sym.py owner <code_addr>   # class sở hữu con trỏ hàm
#       python3 sym.py class <vtable_addr> # tên class của vtable
#       python3 sym.py str <vaddr>         # đọc C-string tại địa chỉ ảo
import sys

SO = '/tmp/re/libroblox.so'
REL = {}
for line in open('/tmp/re/relocs_abs.txt'):
    o, info, t = (int(x, 16) for x in line.split())
    REL[o] = t

DATA = open(SO, 'rb').read()

import re
import subprocess
SECS = []
out = subprocess.check_output(['aarch64-linux-gnu-readelf', '-S', '-W', SO], text=True)
for line in out.splitlines():
    m = re.match(r'\s*\[\s*\d+\]\s+(\S+)\s+(\S+)\s+([0-9a-f]+)\s+([0-9a-f]+)\s+([0-9a-f]+)', line)
    if m:
        SECS.append((m.group(1), int(m.group(3), 16), int(m.group(4), 16), int(m.group(5), 16)))


def vread(vaddr, n):
    for name, addr, off, size in SECS:
        if addr <= vaddr < addr + size and size:
            return DATA[off + (vaddr - addr):off + (vaddr - addr) + n]
    return b''


def cstr(vaddr, maxn=200):
    buf = vread(vaddr, maxn)
    z = buf.find(b'\x00')
    return buf[:z if z >= 0 else maxn].decode('utf-8', 'replace')


def typeinfo_name(typeinfo):
    name_ptr = REL.get(typeinfo + 8)
    if not name_ptr:
        return '?'
    return cstr(name_ptr)


def class_of_vtable(vt):
    ti = REL.get(vt + 8)
    if not ti:
        return f'không thấy typeinfo ở {hex(vt+8)}'
    return typeinfo_name(ti)


def owner(file_ptr):
    hits = [o for o, t in REL.items() if t == file_ptr]
    if not hits:
        return 'không có entry dữ liệu trỏ tới (gọi trực tiếp?)'
    result = []
    for o in hits[:5]:
        v = o
        while v - 8 in REL and (v - 8) % 8 == 0 and v - 8 >= 0x648be40:
            v -= 8
        result.append(f'slot {hex(o)} trong table bắt đầu {hex(v)}: class={class_of_vtable(v)}')
    return '\n'.join(result)


if __name__ == '__main__':
    cmd, addr = sys.argv[1], int(sys.argv[2], 16)
    if cmd == 'owner':
        print(owner(addr))
    elif cmd == 'class':
        print(class_of_vtable(addr))
    elif cmd == 'str':
        print(cstr(addr))
