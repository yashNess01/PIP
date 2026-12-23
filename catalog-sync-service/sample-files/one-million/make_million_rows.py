"""Makes a STABILO test file with N product rows (default 1,000,000) for the catalog-sync-service load test.

    python make_million_rows.py                      -> stabilo_1M_all_valid.csv (every row valid)
    python make_million_rows.py 1000000 1000         -> stabilo_1M_1000_wrong.csv (1,000 rows with price above MRP)

GTINs start with 907 (no other sample file uses it), so the rows never clash with the demo products.
"""
import random, sys

n = int(sys.argv[1]) if len(sys.argv) > 1 else 1_000_000
wrong = int(sys.argv[2]) if len(sys.argv) > 2 else 0
name = sys.argv[3] if len(sys.argv) > 3 else (
    f"stabilo_1M_{wrong}_wrong.csv" if wrong else "stabilo_1M_all_valid.csv")

HEADER = ("gtin,partner_sku,product_name,brand,category,description,mrp,price,currency,gst_rate,hsn_code,"
          "unit_of_measure,net_quantity,image_url,status,launch_date,discontinue_date")
ITEMS = [("Roller pen blue", 90), ("Roller pen black", 90), ("Roller pen red", 90), ("Sketch pens set of 12", 240),
         ("Permanent marker", 60), ("Whiteboard marker", 55), ("Fountain pen", 350), ("Ink cartridge pack", 150),
         ("Correction pen", 45), ("Pen refill pack", 70)]


def gtin12(first11):
    total = sum(int(d) * (3 if i % 2 == 0 else 1) for i, d in enumerate(first11))
    return first11 + str((10 - total % 10) % 10)


random.seed(7)
bad = set(random.sample(range(1, n + 1), wrong)) if wrong else set()
with open(name, "w", newline="\n", encoding="utf-8") as f:
    f.write(HEADER + "\n")
    for i in range(1, n + 1):
        item, mrp = ITEMS[i % len(ITEMS)]
        mrp += i % 50                      # prices vary a little
        price = mrp - (i % 7)
        if i in bad:
            price = mrp + 10               # wrong on purpose: R-PRICE-ABOVE-MRP
        f.write(f"{gtin12(f'907{i:08d}')},M1-STB-{i:07d},Stabilo {item} {i:07d},Stabilo,STAT-PEN,"
                f"Load test row {i},{mrp}.00,{price}.00,INR,18,9608,EA,1,,ACTIVE,2026-01-15,\n")
print(f"{name}: {n} rows, {wrong} wrong")
