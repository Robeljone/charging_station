# Local Telebirr checkout test

## Quick probe (CLI)

Creates a real `merchant/preOrder`, builds a paygate URL (PHP demo path + Java-style RSA-PSS), and prints the paygate redirect/error **without** opening a browser.

```bash
cd /home/robel-kidane/Desktop/projects/charging_station
php tools/telebirr_local_test.php --amount=1 --title=LocalCheckoutTest
```

Optional:

```bash
TELEBIRR_PHP_DIR=/home/robel-kidane/Downloads/telebirr \
  php tools/telebirr_local_test.php --prepay-id=EXISTING_ID
```

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | paygate accepted (or ambiguous non-60320006) |
| 3 | **60320006** — `prepay_id`/`sign` rejected |
| 4 | PHP URL ok, Java-style PSS URL rejected |

## Manual UI (browser)

```bash
php -S 127.0.0.1:8765 -t /home/robel-kidane/Downloads/telebirr
```

Open http://127.0.0.1:8765 — submit an order and open the checkout link.

## What a pass looks like

Paygate should 302 to something like `.../static-pws/static/pcIndex.html` or `mIndex.html` **without** `error_code=60320006`.

## Notes from local runs

- `createOrder` (`/payment/v1/merchant/preOrder`) can return `SUCCESS` + `prepay_id` while paygate still returns **60320006**.
- That means the break is **paygate verification**, not missing query fields in `TelebirrPayUtils`.
- Typical causes: merchant **public key** in Telebirr portal ≠ this private key, or H5/`Checkout` not enabled for the org.
- `Downloads/telebirr/public_key.pem` is mislabeled (it is a private key). Derive the real public key with:

```bash
openssl rsa -in merchant_private.pem -pubout
```
