"""Change Favorite opens fast: use stored sort values instead of calculating full stats for all 275 characters.

CUISort::CreateBufferFromParameterListForSA (only used by CAdjutantSelect) calls CreateCharaParameter for every
character: about 30 database lookups each, 24 ms x 275 = 6.6 s in MuMu. The results (SortFilterCharaParam, 80 bytes)
depend only on the master database, so sort_values.txt holds the game's own results (made with dump_sort.py).
Packed to 22 bytes each in dead FakeApiCaller code. A character that is not in the table is calculated as before.
Make sort_values.txt again if roles, stats or skills in the DB ever change (texts do not matter)."""
import re, struct, subprocess, tempfile, os
VALUES = 'sort_values.txt'    # recorded from the running game, not included here
SITE, ORIG, ROLL_ID = 0x1db2e28, 0x10c85d0, 0x10afa90
TABLE, TABLE_END, CODE, CODE_END = 0x1492800, 0x1494000, 0x1494100, 0x1494e50
LIM = [3, 5, 10]
def records():
    out, cur = [], []
    for l in open(VALUES, errors='replace'):
        m = re.search(r'SOAD\s*: (\w+) (\w+) (\w+) (\w+) (\w+)\s*$', l)
        if not m: continue
        v = [int(x, 16) for x in m.groups()]; assert v[0] == len(cur) // 4
        cur += v[1:]
        if len(cur) == 20: out.append(cur); cur = []
    assert len(out) == 275 and not cur and len({r[0] for r in out}) == 275
    return out
def pack(r):
    assert r[1] == r[14] == r[16] == 0 and r[12] == 0x1ffff and (r[2], r[4]) in ((5, 60), (6, 70)) and r[15] in (1, 8) and r[17] in (1, 4)
    cls = r[3].bit_length() - 1; assert 1 << cls == r[3] and cls < 8 and r[11] < 1024 and r[18] < 32
    order = r[19] - 10000000; assert 0 <= order < 1 << 25
    return struct.pack('<II7H', r[0], order | r[18] << 25 | LIM.index(r[13]) << 30, *r[5:11],
                       r[11] | (r[2] == 6) << 10 | cls << 11 | (r[15] == 8) << 14 | (r[17] == 4) << 15)
ASM = """
    stp x19, x30, [sp, #-32]!
    stp x20, x21, [sp, #16]
    mov x19, x0
    mov x20, x1
    mov w21, w2
    bl ROLL_ID
    adr x9, TABLE
    mov w10, #COUNT
1:  ldr w11, [x9]
    cmp w11, w0
    b.eq 2f
    add x9, x9, #22
    subs w10, w10, #1
    b.ne 1b
    mov x0, x19
    mov x1, x20
    mov w2, w21
    ldp x20, x21, [sp, #16]
    ldp x19, x30, [sp], #32
    b ORIG
2:  ldr w12, [x9, #4]
    ldrh w13, [x9, #20]
    mov w14, w0
    str x14, [x20]
    ubfx w14, w13, #10, #1
    add w14, w14, #5
    str w14, [x20, #0x08]
    mov w15, #10
    mul w14, w14, w15
    add w14, w14, #10
    str w14, [x20, #0x10]
    mov w15, #1
    ubfx w14, w13, #11, #3
    lsl w14, w15, w14
    str w14, [x20, #0x0c]
    ldrh w14, [x9, #8]
    ldrh w15, [x9, #10]
    stp w14, w15, [x20, #0x14]
    ldrh w14, [x9, #12]
    ldrh w15, [x9, #14]
    stp w14, w15, [x20, #0x1c]
    ldrh w14, [x9, #16]
    ldrh w15, [x9, #18]
    stp w14, w15, [x20, #0x24]
    and w14, w13, #0x3ff
    mov w15, #0x1ffff
    stp w14, w15, [x20, #0x2c]
    lsr w14, w12, #30
    cmp w14, #1
    mov w14, #3
    mov w15, #5
    csel w14, w14, w15, lo
    mov w15, #10
    csel w14, w14, w15, ls
    stp w14, wzr, [x20, #0x34]
    tst w13, #0x4000
    mov w14, #1
    mov w15, #8
    csel w14, w15, w14, ne
    stp w14, wzr, [x20, #0x3c]
    tst w13, #0x8000
    mov w14, #1
    mov w15, #4
    csel w14, w15, w14, ne
    ubfx w15, w12, #25, #5
    stp w14, w15, [x20, #0x44]
    and w14, w12, #0x1ffffff
    mov w15, #0x9680
    movk w15, #0x98, lsl #16
    add w14, w14, w15
    str w14, [x20, #0x4c]
    ldp x20, x21, [sp, #16]
    ldp x19, x30, [sp], #32
    ret
"""
def code(n):
    with tempfile.TemporaryDirectory() as d:
        f = lambda x: os.path.join(d, x)
        open(f('a.s'), 'w').write('.text\n.globl _start\n_start:\n' + ASM.replace('COUNT', str(n)))
        subprocess.run(['clang', '--target=aarch64-linux-gnu', '-c', f('a.s'), '-o', f('a.o')], check=True)
        subprocess.run(['ld.lld', '-Ttext', hex(CODE), f'--defsym=ROLL_ID={ROLL_ID}', f'--defsym=TABLE={TABLE}', f'--defsym=ORIG={ORIG}', f('a.o'), '-o', f('a')], check=True)
        subprocess.run(['llvm-objcopy', '-O', 'binary', '-j', '.text', f('a'), f('b')], check=True)
        return open(f('b'), 'rb').read()
def patch(so):
    from unlock_all import SO_IN
    orig = open(SO_IN, 'rb').read(); so = bytearray(so); R = records()
    t = b''.join(map(pack, R)); c = code(len(R))
    for a, d, end in ((TABLE, t, TABLE_END), (CODE, c, CODE_END)):
        assert a + len(d) <= end and so[a:a + len(d)] == orig[a:a + len(d)], 'space already used'
        so[a:a + len(d)] = d
    bl = lambda x: 0x94000000 | (((x - SITE) >> 2) & 0x3ffffff)
    assert struct.unpack_from('<I', so, SITE)[0] == bl(ORIG)
    struct.pack_into('<I', so, SITE, bl(CODE))
    return bytes(so)
