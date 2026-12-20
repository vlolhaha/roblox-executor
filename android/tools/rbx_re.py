#!/usr/bin/env python3
# re.py - công cụ phân tích ARM64 tối giản cho libroblox.so
# Dùng: python3 re.py refs <addr>   # code tham chiếu tới địa chỉ (adrp+add/ldr)
#       python3 re.py callers <addr> # các lệnh BL gọi tới hàm
#       python3 re.py dis <addr> [n] # disassemble quanh địa chỉ
import re
import struct
import subprocess
import sys

SO = '/tmp/re/libroblox.so'
OBJDUMP = 'aarch64-linux-gnu-objdump'


def sections():
    out = subprocess.check_output(['aarch64-linux-gnu-readelf', '-S', '-W', SO], text=True)
    secs = {}
    for line in out.splitlines():
        m = re.match(r'\s*\[\s*\d+\]\s+(\S+)\s+(\S+)\s+([0-9a-f]+)\s+([0-9a-f]+)\s+([0-9a-f]+)', line)
        if m:
            name, typ, addr, off, size = m.groups()
            secs[name] = dict(addr=int(addr, 16), off=int(off, 16), size=int(size, 16))
    return secs


SECS = sections()
TEXT = SECS['.text']
with open(SO, 'rb') as f:
    f.seek(TEXT['off'])
    TEXT_BYTES = f.read(TEXT['size'])
TEXT_VA = TEXT['addr']


def sext(v, bits):
    if v & (1 << (bits - 1)):
        v -= 1 << bits
    return v


def refs(target):
    """Tìm các điểm code load địa chỉ data `target` qua ADRP + ADD/LDR."""
    hits = []
    for i in range(0, len(TEXT_BYTES) - 16, 4):
        w = struct.unpack_from('<I', TEXT_BYTES, i)[0]
        if (w & 0x9F000000) != 0x90000000:  # ADRP
            continue
        rd = w & 0x1F
        imm = ((w >> 5) & 0x7FFFF) << 2 | ((w >> 29) & 0x3)
        imm = sext(imm, 21) << 12
        page = ((TEXT_VA + i) & ~0xFFF) + imm
        for j in range(1, 25):
            if i + j * 4 + 4 > len(TEXT_BYTES):
                break
            w2 = struct.unpack_from('<I', TEXT_BYTES, i + j * 4)[0]
            # ADD Xd, Xn, #imm12  (64-bit)
            if (w2 & 0x7F800000) == 0x11000000 and ((w2 >> 31) & 1) == 1 and ((w2 >> 30) & 1) == 0:
                if ((w2 >> 5) & 0x1F) == rd:
                    imm12 = (w2 >> 10) & 0xFFF
                    sh = (w2 >> 22) & 1
                    addr = page + (imm12 << (12 if sh else 0))
                    if addr == target:
                        hits.append(TEXT_VA + i)
            # LDR Xt, [Xn, #imm12*8] (64-bit unsigned offset)
            if (w2 & 0xFFC00000) == 0xF9400000 and ((w2 >> 5) & 0x1F) == rd:
                addr = page + ((w2 >> 10) & 0xFFF) * 8
                if addr == target:
                    hits.append(TEXT_VA + i)
    return sorted(set(hits))


def callers(target):
    """Tìm lệnh BL nhắm tới `target`."""
    hits = []
    for i in range(0, len(TEXT_BYTES) - 4, 4):
        w = struct.unpack_from('<I', TEXT_BYTES, i)[0]
        if (w & 0xFC000000) != 0x94000000:
            continue
        imm = sext(w & 0x3FFFFFF, 26)
        if TEXT_VA + i + imm * 4 == target:
            hits.append(TEXT_VA + i)
    return hits


def funcstart(addr, window=0x10000):
    """Quét ngược tìm prologue gần nhất (stp x29,x30 pre-index hoặc sub sp)."""
    lo = max(TEXT_VA, addr - window)
    i = (addr - 4 - lo) // 4 * 4
    while i >= 0:
        w = struct.unpack_from('<I', TEXT_BYTES, lo - TEXT_VA + i)[0]
        # STP pre-index 64-bit: 0xA98xxxxx, Rt=29, Rt2=30
        if (w & 0xFFC00000) == 0xA9800000 and (w & 0x1F) == 29 and ((w >> 10) & 0x1F) == 30:
            return lo + i
        # SUB sp, sp, #imm (64-bit)
        if (w & 0xFF800000) == 0xD1000000 and ((w >> 5) & 0x1F) == 31 and (w & 0x1F) == 31:
            return lo + i
        i -= 4
    return 0


def taint_refs(target, window=48):
    """Như refs() nhưng theo dõi thanh ghi qua mov/add/ldr (đơn giản hoá)."""
    hits = []
    regs = {}  # reg -> (value, age)
    for i in range(0, len(TEXT_BYTES) - 4, 4):
        w = struct.unpack_from('<I', TEXT_BYTES, i)[0]
        pc = TEXT_VA + i
        # tăng age, hết hạn thì xoá
        for r in list(regs):
            v, a = regs[r]
            if a + 1 > window:
                del regs[r]
            else:
                regs[r] = (v, a + 1)
        rd = w & 0x1F
        rn = (w >> 5) & 0x1F
        if (w & 0x9F000000) == 0x90000000:  # ADRP
            imm = ((w >> 5) & 0x7FFFF) << 2 | ((w >> 29) & 0x3)
            imm = sext(imm, 21) << 12
            regs[rd] = (((pc & ~0xFFF) + imm), 0)
            continue
        # MOV Xd, Xm  (ORR Xd, XZR, Xm)
        if (w & 0xFFE0FFE0) == 0xAA0003E0:
            rm = (w >> 16) & 0x1F
            if rm in regs:
                regs[rd] = (regs[rm][0], 0)
            else:
                regs.pop(rd, None)
            continue
        # ADD Xd, Xn, #imm
        if (w & 0x7F800000) == 0x11000000 and ((w >> 31) & 1) == 1 and ((w >> 30) & 1) == 0:
            if rn in regs:
                val = regs[rn][0] + ((w >> 10) & 0xFFF) * (0x1000 if (w >> 22) & 1 else 1)
                if val == target:
                    hits.append(pc)
                regs[rd] = (val, 0)
            else:
                regs.pop(rd, None)
            continue
        # LDR Xt, [Xn, #imm12*8]
        if (w & 0xFFC00000) == 0xF9400000:
            if rn in regs and regs[rn][0] + ((w >> 10) & 0xFFF) * 8 == target:
                hits.append(pc)
            regs.pop(rd, None)
            continue
        # mọi lệnh khác có ghi rd thì bỏ taint
        regs.pop(rd, None)
    return sorted(set(hits))


def dis(addr, n=40):
    start = addr - 0x40
    if start < TEXT_VA:
        start = TEXT_VA
    end = addr + n * 4
    out = subprocess.check_output(
        [OBJDUMP, '-d', '--start-address', hex(start), '--stop-address', hex(end),
         '--no-show-raw-insn', SO], text=True, stderr=subprocess.DEVNULL)
    return '\n'.join(l for l in out.splitlines() if re.match(r'\s+[0-9a-f]+:', l))


def main():
    cmd = sys.argv[1]
    addr = int(sys.argv[2], 16)
    if cmd == 'refs':
        for h in refs(addr):
            print(hex(h))
    elif cmd == 'callers':
        for h in callers(addr):
            print(hex(h))
    elif cmd == 'dis':
        n = int(sys.argv[3]) if len(sys.argv) > 3 else 40
        print(dis(addr, n))
    elif cmd == 'taint':
        for h in taint_refs(addr):
            print(hex(h))
    elif cmd == 'func':
        f = funcstart(addr)
        print('func:', hex(f) if f else '?')
        if f:
            for c in callers(f):
                print('caller:', hex(c))


if __name__ == '__main__':
    main()
