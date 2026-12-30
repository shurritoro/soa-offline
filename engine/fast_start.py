"""Skip the long 'Checking data...' wait after the title screen.

CPhase_DataDownload::Progress waits for CAddShaderCacheManager::IsCompletePrepared(), i.e. until the engine has
compiled its whole extra shader list. ReloadMaster() limits that work to ONE step per frame, so it takes
1000-2000 frames. We wait for IsPrepared() instead (the list is loaded), like the game's own Arena mode does.
The rest keeps compiling one step per frame in the background, and any shader that is drawn before its turn
is compiled on demand as usual."""
import struct
IS_PREPARED = 0x114968c
CALLS = (0x17c162c, 0x17c0f10)      # bl CAddShaderCacheManager::IsCompletePrepared (via plt 0x10e54e0)
def patch(so):
    so = bytearray(so)
    assert struct.unpack_from('<4I', so, IS_PREPARED) == (0xb9403808, 0x7100111f, 0x1a9f17e0, 0xd65f03c0)
    for a in CALLS:
        old = struct.unpack_from('<I', so, a)[0]
        assert old == 0x94000000 | (((0x10e54e0 - a) >> 2) & 0x3ffffff), hex(a)
        struct.pack_into('<I', so, a, 0x94000000 | (((IS_PREPARED - a) >> 2) & 0x3ffffff))
    return bytes(so)

"""Change Favorite: CAdjutantSelect::CreateCharaList searches a vector of CMasterParameterRoleElement (4800 bytes, many
sub-objects) and copy-constructs every element it looks at, only to read three numbers: hundreds of thousands of
copies. Read the numbers from the element itself (x21) and drop the copies. Same offsets as the copy at sp+0x60."""
CTOR, DTOR, NOP = 0x10dfce0, 0x10cc880, 0xd503201f
CALL = {0x1818480: CTOR, 0x1818494: DTOR, 0x18184bc: DTOR, 0x1818500: CTOR, 0x1818530: DTOR, 0x1818558: DTOR}
LOAD = {0x1818484: (8, 0x98), 0x18184b0: (25, 0x608), 0x18184b4: (20, 0x1f8), 0x1818508: (9, 0x2d8), 0x1818514: (8, 0x608),
        0x1818520: (8, 0x1f8), 0x1818544: (8, 0x98), 0x1818550: (8, 0x608)}      # addr: (register, sp offset)
def favorite(so):
    so = bytearray(so)
    ldr = lambda rt, rn, off: 0xb9400000 | (off // 4) << 10 | rn << 5 | rt
    def swap(a, old, new):
        assert struct.unpack_from('<I', so, a)[0] == old, hex(a)
        struct.pack_into('<I', so, a, new)
    for a, t in CALL.items(): swap(a, 0x94000000 | (((t - a) >> 2) & 0x3ffffff), NOP)
    for a, (r, off) in LOAD.items(): swap(a, ldr(r, 31, off), ldr(r, 21, off - 0x60))
    return bytes(so)
