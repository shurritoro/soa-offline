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
