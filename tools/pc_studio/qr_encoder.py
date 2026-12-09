"""纯 Python 标准库 ISO/IEC 18004 QR Code 编码器（Byte 模式，EC Level M，Version 1~6）。"""

from typing import List, Tuple

_GF_EXP = [0] * 512
_GF_LOG = [0] * 256

def _init_gf() -> None:
    x = 1
    for i in range(255):
        _GF_EXP[i] = x
        _GF_LOG[x] = i
        x <<= 1
        if x & 0x100:
            x ^= 0x11D
    for i in range(255, 512):
        _GF_EXP[i] = _GF_EXP[i - 255]

_init_gf()


def _gf_mul(a: int, b: int) -> int:
    if a == 0 or b == 0:
        return 0
    return _GF_EXP[_GF_LOG[a] + _GF_LOG[b]]


def _rs_generator(ec_len: int) -> List[int]:
    poly = [1]
    for i in range(ec_len):
        next_poly = [0] * (len(poly) + 1)
        factor = _GF_EXP[i]
        for j, coef in enumerate(poly):
            next_poly[j] ^= coef
            next_poly[j + 1] ^= _gf_mul(coef, factor)
        poly = next_poly
    return poly


def _rs_remainder(data: List[int], ec_len: int) -> List[int]:
    gen = _rs_generator(ec_len)
    res = list(data) + [0] * ec_len
    for i in range(len(data)):
        coef = res[i]
        if coef != 0:
            for j in range(1, len(gen)):
                res[i + j] ^= _gf_mul(gen[j], coef)
    return res[len(data):]


# (version, total_data_bytes, num_blocks, block_data_bytes, block_ec_bytes, align_coords)
_VERSION_SPECS: List[Tuple[int, int, int, int, int, List[int]]] = [
    (1, 16, 1, 16, 10, []),
    (2, 28, 1, 28, 16, [6, 18]),
    (3, 44, 1, 44, 26, [6, 22]),
    (4, 64, 2, 32, 18, [6, 26]),
    (5, 86, 2, 43, 24, [6, 30]),
    (6, 108, 4, 27, 16, [6, 34]),
]


def _encode_codewords(payload: bytes) -> Tuple[int, List[int], List[int]]:
    n = len(payload)
    chosen = None
    for spec in _VERSION_SPECS:
        # 4 bits mode + 8 bits len + 8*n data bits <= total_data_bytes * 8
        if (12 + 8 * n) <= spec[1] * 8:
            chosen = spec
            break
    if chosen is None:
        raise ValueError(f"QR payload too long ({n} bytes > 106)")

    version, total_data, num_blocks, block_data, block_ec, align = chosen

    bits: List[int] = []
    def push_bits(val: int, width: int) -> None:
        for shift in range(width - 1, -1, -1):
            bits.append((val >> shift) & 1)

    push_bits(0b0100, 4)  # Byte mode
    push_bits(n, 8)
    for b in payload:
        push_bits(b, 8)

    max_bits = total_data * 8
    term = min(4, max_bits - len(bits))
    push_bits(0, term)
    while len(bits) % 8 != 0:
        bits.append(0)

    data_bytes: List[int] = []
    for i in range(0, len(bits), 8):
        val = 0
        for b in bits[i:i + 8]:
            val = (val << 1) | b
        data_bytes.append(val)

    pad = [0xEC, 0x11]
    idx = 0
    while len(data_bytes) < total_data:
        data_bytes.append(pad[idx % 2])
        idx += 1

    blocks_data: List[List[int]] = []
    blocks_ec: List[List[int]] = []
    offset = 0
    for _ in range(num_blocks):
        blk = data_bytes[offset:offset + block_data]
        offset += block_data
        blocks_data.append(blk)
        blocks_ec.append(_rs_remainder(blk, block_ec))

    interleaved: List[int] = []
    for i in range(block_data):
        for blk in blocks_data:
            interleaved.append(blk[i])
    for i in range(block_ec):
        for ec in blocks_ec:
            interleaved.append(ec[i])

    return version, interleaved, align


def _build_matrix(version: int, codewords: List[int], align: List[int]) -> List[List[int]]:
    size = version * 4 + 17
    mat = [[-1] * size for _ in range(size)]
    is_func = [[False] * size for _ in range(size)]

    def set_func(r: int, c: int, val: int) -> None:
        if 0 <= r < size and 0 <= c < size:
            mat[r][c] = val
            is_func[r][c] = True

    def draw_finder(top: int, left: int) -> None:
        for dr in range(-1, 8):
            for dc in range(-1, 8):
                r, c = top + dr, left + dc
                if not (0 <= r < size and 0 <= c < size):
                    continue
                if dr in (-1, 7) or dc in (-1, 7):
                    set_func(r, c, 0)
                elif dr in (0, 6) or dc in (0, 6) or (2 <= dr <= 4 and 2 <= dc <= 4):
                    set_func(r, c, 1)
                else:
                    set_func(r, c, 0)

    draw_finder(0, 0)
    draw_finder(0, size - 7)
    draw_finder(size - 7, 0)

    # Timing patterns
    for i in range(8, size - 8):
        v = 1 if i % 2 == 0 else 0
        if not is_func[6][i]:
            set_func(6, i, v)
        if not is_func[i][6]:
            set_func(i, 6, v)

    # Alignment patterns
    for ar in align:
        for ac in align:
            if (ar == 6 and ac == 6) or (ar == 6 and ac == size - 7) or (ar == size - 7 and ac == 6):
                continue
            for dr in range(-2, 3):
                for dc in range(-2, 3):
                    val = 1 if (abs(dr) == 2 or abs(dc) == 2 or (dr == 0 and dc == 0)) else 0
                    set_func(ar + dr, ac + dc, val)

    # Dark module + reserve format info areas
    set_func(size - 8, 8, 1)
    for i in range(9):
        if not is_func[8][i]:
            set_func(8, i, 0)
        if not is_func[i][8]:
            set_func(i, 8, 0)
    for i in range(8):
        set_func(8, size - 1 - i, 0)
    for i in range(7):
        set_func(size - 1 - i, 8, 0)

    # Place data bits
    bit_stream: List[int] = []
    for cw in codewords:
        for s in range(7, -1, -1):
            bit_stream.append((cw >> s) & 1)

    bit_idx = 0
    col = size - 1
    upward = True
    while col > 0:
        if col == 6:
            col -= 1
        row_range = range(size - 1, -1, -1) if upward else range(size)
        for r in row_range:
            for dc in (0, -1):
                c = col + dc
                if not is_func[r][c]:
                    b = bit_stream[bit_idx] if bit_idx < len(bit_stream) else 0
                    bit_idx += 1
                    mat[r][c] = b
        col -= 2
        upward = not upward

    # Try masks 0..7 and pick best
    def mask_cond(m: int, r: int, c: int) -> bool:
        if m == 0: return (r + c) % 2 == 0
        if m == 1: return r % 2 == 0
        if m == 2: return c % 3 == 0
        if m == 3: return (r + c) % 3 == 0
        if m == 4: return (r // 2 + c // 3) % 2 == 0
        if m == 5: return ((r * c) % 2 + (r * c) % 3) == 0
        if m == 6: return (((r * c) % 2 + (r * c) % 3) % 2) == 0
        return (((r + c) % 2 + (r * c) % 3) % 2) == 0

    best_mat = None
    best_penalty = 10**9

    for m in range(8):
        cand = [row[:] for row in mat]
        for r in range(size):
            for c in range(size):
                if not is_func[r][c] and mask_cond(m, r, c):
                    cand[r][c] ^= 1
        _apply_format_bits(cand, size, m)
        pen = _penalty_score(cand, size)
        if pen < best_penalty:
            best_penalty = pen
            best_mat = cand

    return best_mat if best_mat is not None else mat


def _apply_format_bits(mat: List[List[int]], size: int, mask: int) -> None:
    # EC Level M = 00
    data = (0b00 << 3) | mask
    rem = data << 10
    for i in range(14, 9, -1):
        if (rem >> i) & 1:
            rem ^= (0x537 << (i - 10))
    fmt = ((data << 10) | rem) ^ 0x5412

    def fbit(idx: int) -> int:
        return (fmt >> idx) & 1

    # Copy 1: around top-left finder (bits 14..0)
    for i in range(6):
        mat[8][i] = fbit(14 - i)
    mat[8][7] = fbit(8)
    mat[8][8] = fbit(7)
    mat[7][8] = fbit(6)
    for i in range(6):
        mat[5 - i][8] = fbit(5 - i)

    # Copy 2: bottom-left (bits 14..8) and top-right (bits 7..0)
    for i in range(7):
        mat[size - 1 - i][8] = fbit(14 - i)
    for i in range(8):
        mat[8][size - 8 + i] = fbit(7 - i)


def _penalty_score(mat: List[List[int]], size: int) -> int:
    pen = 0
    for r in range(size):
        run_val = mat[r][0]
        run_len = 1
        for c in range(1, size):
            if mat[r][c] == run_val:
                run_len += 1
            else:
                if run_len >= 5:
                    pen += 3 + (run_len - 5)
                run_val = mat[r][c]
                run_len = 1
        if run_len >= 5:
            pen += 3 + (run_len - 5)
    for c in range(size):
        run_val = mat[0][c]
        run_len = 1
        for r in range(1, size):
            if mat[r][c] == run_val:
                run_len += 1
            else:
                if run_len >= 5:
                    pen += 3 + (run_len - 5)
                run_val = mat[r][c]
                run_len = 1
        if run_len >= 5:
            pen += 3 + (run_len - 5)
    for r in range(size - 1):
        for c in range(size - 1):
            v = mat[r][c]
            if v == mat[r][c + 1] == mat[r + 1][c] == mat[r + 1][c + 1]:
                pen += 3
    return pen


def encode_qr_matrix(text: str) -> List[List[int]]:
    version, cw, align = _encode_codewords(text.encode("utf-8"))
    return _build_matrix(version, cw, align)


def render_qr_svg(text: str, module_px: int = 8, border: int = 4) -> str:
    matrix = encode_qr_matrix(text)
    size = len(matrix)
    total = (size + border * 2) * module_px
    rects = []
    for r, row in enumerate(matrix):
        for c, val in enumerate(row):
            if val == 1:
                x = (c + border) * module_px
                y = (r + border) * module_px
                rects.append(f'<rect x="{x}" y="{y}" width="{module_px}" height="{module_px}"/>')
    body = "".join(rects)
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {total} {total}" '
        f'width="{total}" height="{total}" shape-rendering="crispEdges">'
        f'<rect width="100%" height="100%" fill="#ffffff"/>'
        f'<g fill="#000000">{body}</g>'
        f'</svg>'
    )
