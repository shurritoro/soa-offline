"""Make the game read its 'fastfollow' and 'ondemand1' asset packs from a plain folder on the device:
<externalDataPath>/assetpack/...  = /sdcard/Android/data/<package>/files/assetpack/...
CGameAssetPackManager::Progress_Setup normally asks Play Core where each pack is. We answer for it:
location found, storage = files (isApk = 0), path = m_pAndroidApp->activity->externalDataPath."""
import struct
NOP = 0xd503201f
P = {  # addr: (expected or None for bl, new)
 0x1e51968: (None, 0x2a1f03e0),        # bl getAssetPackLocation -> mov w0, wzr
 0x1e51970: (0xf94003e0, 0x2a1f03f5),  # mov  w21, wzr            (storage method: files)
 0x1e51974: (None, 0xb0000008),        # adrp x8, 0x2bc4000       (filled in below)
 0x1e51978: (0xf94003e8, 0xf9431508),  # ldr  x8, [x8, #0x628]    (&Aska::Global::m_pAndroidApp)
 0x1e5197c: (0x2a0003f5, 0xf9400108),  # ldr  x8, [x8]
 0x1e51980: (0xaa0803e0, 0xf9400d08),  # ldr  x8, [x8, #0x18]     (ANativeActivity)
 0x1e51984: (None, 0xf9401500),        # ldr  x0, [x8, #0x28]     (externalDataPath)
 0x1e51c10: (None, NOP),               # bl AssetPackLocation_destroy
}
def adrp(pc, t, rd):
    imm = ((t & ~0xfff) - (pc & ~0xfff)) >> 12
    return 0x90000000 | ((imm & 3) << 29) | (((imm >> 2) & 0x7ffff) << 5) | rd
def patch(so):
    so = bytearray(so)
    for a, (old, new) in P.items():
        w = struct.unpack_from('<I', so, a)[0]
        assert (w >> 26 == 0x25) if old is None else w == old, hex(a)
        if a == 0x1e51974: new = adrp(a, 0x2bc4000, 8)
        struct.pack_into('<I', so, a, new)
    return bytes(so)

# ---- all packs in the folder (app without game data inside) ----
CAVE = 0x1494000          # dead FakeApiCaller code, after unlock_all's table
SET, SETUP = 0x1e5117c, 0x1e51908
def _b(pc, t, link=False): return (0x94000000 if link else 0x14000000) | (((t - pc) >> 2) & 0x3ffffff)
def patch_all(so):
    """installtime pack: start as 'not ready' and resolve all three packs to the folder at the end of
    CGameAssetPackManager::Initialize (same timing as the original, where installtime is ready at once).
    Also carry on when Play Core can't initialise (phones without Google Play)."""
    so = bytearray(patch(so))
    def rd(a): return struct.unpack_from('<I', so, a)[0]
    def wr(a, v): struct.pack_into('<I', so, a, v)
    assert rd(0x1e51120) == 0x320007e2; wr(0x1e51120, 0x2a1f03e2)       # orr w2,wzr,#3 -> mov w2,wzr
    assert rd(0x1e51178) >> 26 == 5;    wr(0x1e51178, _b(0x1e51178, CAVE))
    code = [0xa9be7bfd, 0xf9000be0,                                      # stp x29,x30,[sp,#-0x20]! ; str x0,[sp,#0x10]
            'SET', 0xf9400be0, 0xd1046000,                              # bl Set ; ldr x0 ; sub x0,x0,#0x118
            'SETUP', 0xf9400be0, 0xd1046000, 0xb900181f,                # bl Progress_Setup ; ... ; str wzr,[x0,#0x18]
            0xa8c27bfd, 0xd65f03c0]                                     # ldp x29,x30,[sp],#0x20 ; ret
    for i, c in enumerate(code):
        a = CAVE + 4 * i
        wr(a, _b(a, {'SET': SET, 'SETUP': SETUP}[c], True) if isinstance(c, str) else c)
    assert rd(0x1e5183c) & 0xff00001f == 0x34000000; wr(0x1e5183c, _b(0x1e5183c, 0x1e5186c))  # cbz w0 -> b
    return bytes(so)
