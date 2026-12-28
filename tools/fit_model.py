"""Property checks for the 1D non-rotated fit policy. No engine dependency."""
import random
from math import isclose

def fit(D, M, L, R, p, a, b):
    # Scaled pixels. D = full viewport extent, M = scaled map extent.
    if b-a > D-L-R-2*p + 1e-8:
        return None
    low0, high0 = min(0, M-D), max(0, M-D)
    ratio = (max(L, R) + p) / D
    extra = ratio * min(D, M)
    ideal = (a+b-(D+L-R))/2
    return min(high0+extra, max(low0-extra, ideal)), ratio

def check():
    rnd = random.Random(7831)
    for _ in range(100000):
        D = rnd.randint(8, 4096)
        M = 2 ** rnd.uniform(-2, 29)
        L = rnd.randrange(D-2)
        R = rnd.randrange(D-L-1)
        p = rnd.randrange((D-L-R+1)//2)
        a = M * rnd.random()
        b = a + rnd.random() * min(M-a, D-L-R-2*p)
        s, ratio = fit(D, M, L, R, p, a, b)
        assert 0 <= ratio <= 1
        assert L + p - 1e-6 <= a - s <= b - s <= D - R - p + 1e-6
    s, r = fit(512, 1024, 0, 192, 16, 0.87*1024, 0.99*1024)
    assert r == 0.40625 and isclose(0.99*1024-s, 293.76)
    assert fit(512, 1024, 0, 192, 16, 0, 512) is None
    print("OK: 100000 feasible axes, edge case and infeasible case")
if __name__ == "__main__":
    check()

