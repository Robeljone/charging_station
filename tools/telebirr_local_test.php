#!/usr/bin/env php
<?php
/**
 * Local Telebirr H5 checkout probe.
 *
 * Uses the working PHP TelebirrService to:
 *  1) create a fresh merchant/preOrder
 *  2) build a paygate checkout URL (same as TelebirrPayUtils.buildCheckoutUrl)
 *  3) optionally rebuild the URL with a Java-style RSA-PSS signer (Python)
 *  4) GET paygate without following redirects and print the result
 *
 * Usage:
 *   php tools/telebirr_local_test.php
 *   php tools/telebirr_local_test.php --amount=1 --title=LocalTest
 *   php tools/telebirr_local_test.php --prepay-id=EXISTING_PREPAY_ID
 *
 * Env override (optional):
 *   TELEBIRR_PHP_DIR=/path/to/Downloads/telebirr
 */

declare(strict_types=1);

$opts = getopt('', ['amount::', 'title::', 'prepay-id::', 'skip-probe', 'help']);
if (isset($opts['help'])) {
    fwrite(STDOUT, "Usage: php tools/telebirr_local_test.php [--amount=1] [--title=LocalTest] [--prepay-id=ID] [--skip-probe]\n");
    exit(0);
}

$phpDir = getenv('TELEBIRR_PHP_DIR') ?: '/home/robel-kidane/Downloads/telebirr';
$autoload = $phpDir . '/telebirr.php';
$helpers = $phpDir . '/telebirr_helpers.php';
if (!is_file($autoload) || !is_file($helpers)) {
    fwrite(STDERR, "Cannot find Telebirr PHP demo at {$phpDir}\nSet TELEBIRR_PHP_DIR to the folder that contains telebirr.php\n");
    exit(1);
}

require $autoload;
require $helpers;

$amount = $opts['amount'] ?? '1';
$title = $opts['title'] ?? 'LocalCheckoutTest';
$prepayId = $opts['prepay-id'] ?? null;
$skipProbe = array_key_exists('skip-probe', $opts);

function section(string $title): void
{
    fwrite(STDOUT, "\n=== {$title} ===\n");
}

function probePaygate(string $checkoutUrl): array
{
    $ch = curl_init($checkoutUrl);
    curl_setopt_array($ch, [
        CURLOPT_RETURNTRANSFER => true,
        CURLOPT_HEADER => true,
        CURLOPT_NOBODY => false,
        CURLOPT_FOLLOWLOCATION => false,
        CURLOPT_SSL_VERIFYPEER => false,
        CURLOPT_SSL_VERIFYHOST => false,
        CURLOPT_TIMEOUT => 30,
        CURLOPT_USERAGENT => 'telebirr-local-test/1.0',
    ]);
    $raw = curl_exec($ch);
    $status = (int) curl_getinfo($ch, CURLINFO_HTTP_CODE);
    $err = curl_error($ch);
    curl_close($ch);

    if ($raw === false) {
        return ['ok' => false, 'status' => $status, 'error' => $err, 'location' => null, 'body' => null];
    }

    $parts = explode("\r\n\r\n", $raw, 2);
    $headers = $parts[0] ?? '';
    $body = $parts[1] ?? '';
    $location = null;
    foreach (explode("\r\n", $headers) as $line) {
        if (stripos($line, 'Location:') === 0) {
            $location = trim(substr($line, 9));
            break;
        }
    }

    $errorCode = null;
    $errorMsg = null;
    if ($location) {
        $q = parse_url($location, PHP_URL_QUERY);
        parse_str((string) $q, $qp);
        $errorCode = $qp['error_code'] ?? null;
        $errorMsg = isset($qp['error_msg']) ? urldecode((string) $qp['error_msg']) : null;
    }

    return [
        'ok' => true,
        'status' => $status,
        'location' => $location,
        'error_code' => $errorCode,
        'error_msg' => $errorMsg,
        'body' => substr($body, 0, 500),
    ];
}

function javaStyleSign(string $rawToSign, string $privateKeyPath): ?string
{
    $py = <<<'PY'
import sys, base64
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding

pem_path, content = sys.argv[1], sys.argv[2]
with open(pem_path, 'rb') as f:
    key = serialization.load_pem_private_key(f.read(), password=None)
sig = key.sign(
    content.encode('utf-8'),
    padding.PSS(mgf=padding.MGF1(hashes.SHA256()), salt_length=32),
    hashes.SHA256(),
)
print(base64.b64encode(sig).decode('ascii'))
PY;

    $cmd = ['python3', '-c', $py, $privateKeyPath, $rawToSign];
    $descriptors = [1 => ['pipe', 'w'], 2 => ['pipe', 'w']];
    $proc = proc_open($cmd, $descriptors, $pipes, null, null);
    if (!is_resource($proc)) {
        return null;
    }
    $out = stream_get_contents($pipes[1]);
    $err = stream_get_contents($pipes[2]);
    fclose($pipes[1]);
    fclose($pipes[2]);
    $code = proc_close($proc);
    if ($code !== 0) {
        fwrite(STDERR, "Java-style signer failed: {$err}\n");
        return null;
    }
    return trim((string) $out);
}

function buildCheckoutLikeJava(string $webBase, string $appid, string $merchCode, string $prepayId, string $nonce, string $timestamp, string $sign): string
{
    $data = [
        'appid' => $appid,
        'merch_code' => $merchCode,
        'nonce_str' => $nonce,
        'prepay_id' => $prepayId,
        'timestamp' => $timestamp,
        'sign_type' => 'SHA256WithRSA',
        'sign' => $sign,
    ];
    return $webBase . http_build_query($data, '', '&', PHP_QUERY_RFC3986) . '&version=1.0&trade_type=Checkout';
}

try {
    $telebirr = new TelebirrService();
} catch (Throwable $e) {
    fwrite(STDERR, "Failed to init TelebirrService: {$e->getMessage()}\n");
    exit(1);
}

$merchantAppId = getenv('TELEBIRR_MERCHANT_ID') ?: '1560500932224004';
$merchantCode = getenv('TELEBIRR_SHORT_CODE') ?: '515645';
$webBase = getenv('TELEBIRR_WEB_BASE_URL') ?: 'https://superapp.ethiomobilemoney.et:38443/payment/web/paygate?';
$privateKeyPath = $phpDir . '/private_key.pem';
$projectKeyPath = dirname(__DIR__) . '/merchant_private.pem';

section('Key check');
$phpFp = hash_file('sha256', $privateKeyPath);
$projFp = is_file($projectKeyPath) ? hash_file('sha256', $projectKeyPath) : null;
fwrite(STDOUT, "PHP key:     {$privateKeyPath}\n");
fwrite(STDOUT, "Project key: {$projectKeyPath}\n");
fwrite(STDOUT, "Same key:    " . ($projFp && hash_equals($phpFp, $projFp) ? 'YES' : 'NO / missing') . "\n");

$orderResponse = null;
$merchantOrderId = null;

if ($prepayId) {
    section('Using provided prepay_id');
    fwrite(STDOUT, "prepay_id={$prepayId}\n");
} else {
    section('Create order (merchant/preOrder)');
    fwrite(STDOUT, "title={$title} amount={$amount}\n");
    $orderResponse = $telebirr->createOrder($title, $amount);
    $prepayId = telebirr_find_prepay_id($orderResponse);
    $merchantOrderId = telebirr_find_merchant_order_id($orderResponse);
    fwrite(STDOUT, "result=" . ($orderResponse['result'] ?? '') . " code=" . ($orderResponse['code'] ?? '') . "\n");
    fwrite(STDOUT, "merch_order_id={$merchantOrderId}\n");
    fwrite(STDOUT, "prepay_id={$prepayId}\n");
    if (!empty($orderResponse['biz_content']['raw_request'])) {
        fwrite(STDOUT, "raw_request=" . $orderResponse['biz_content']['raw_request'] . "\n");
    }
    if (!$prepayId) {
        fwrite(STDERR, "No prepay_id in response:\n" . json_encode($orderResponse, JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES) . "\n");
        exit(2);
    }
}

section('PHP checkout URL (working demo path)');
$phpCheckout = $telebirr->generateCheckoutUrl($prepayId);
fwrite(STDOUT, $phpCheckout . "\n");

section('Java-style checkout URL (same inputs)');
$query = parse_url($phpCheckout, PHP_URL_QUERY);
parse_str((string) $query, $qp);
$nonce = $qp['nonce_str'] ?? bin2hex(random_bytes(16));
$timestamp = $qp['timestamp'] ?? (string) time();
$rawToSign = "appid={$merchantAppId}&merch_code={$merchantCode}&nonce_str={$nonce}&prepay_id={$prepayId}&timestamp={$timestamp}";
fwrite(STDOUT, "rawToSign={$rawToSign}\n");

$javaSign = javaStyleSign($rawToSign, is_file($projectKeyPath) ? $projectKeyPath : $privateKeyPath);
if ($javaSign === null) {
    fwrite(STDERR, "Skipping Java-style rebuild (signer unavailable)\n");
    $javaCheckout = null;
} else {
    $javaCheckout = buildCheckoutLikeJava($webBase, $merchantAppId, $merchantCode, $prepayId, $nonce, $timestamp, $javaSign);
    fwrite(STDOUT, "javaSign={$javaSign}\n");
    fwrite(STDOUT, "phpSign =" . ($qp['sign'] ?? '') . "\n");
    fwrite(STDOUT, "signs_equal=" . (($qp['sign'] ?? '') === $javaSign ? 'YES (PSS is deterministic here? unusual)' : 'NO (expected for PSS)') . "\n");
    fwrite(STDOUT, $javaCheckout . "\n");
}

if ($skipProbe) {
    section('Done (probe skipped)');
    exit(0);
}

section('Probe paygate (PHP URL)');
$phpProbe = probePaygate($phpCheckout);
fwrite(STDOUT, json_encode($phpProbe, JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES) . "\n");

if ($javaCheckout) {
    section('Probe paygate (Java-style URL)');
    $javaProbe = probePaygate($javaCheckout);
    fwrite(STDOUT, json_encode($javaProbe, JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES) . "\n");
}

section('Merchant public key fingerprint (must match Telebirr portal)');
$pubOut = [];
$pubCode = 0;
exec(
    'openssl rsa -in '
    . escapeshellarg(is_file($projectKeyPath) ? $projectKeyPath : $privateKeyPath)
    . ' -pubout 2>/dev/null | openssl rsa -pubin -pubout -outform DER 2>/dev/null | sha256sum',
    $pubOut,
    $pubCode
);
fwrite(STDOUT, trim($pubOut[0] ?? '(openssl failed)') . "\n");
fwrite(STDOUT, "Compare this with the public key registered for appid {$merchantAppId} in the Telebirr merchant portal.\n");
fwrite(STDOUT, "If they differ, paygate will return 60320006 for every checkout URL.\n");

section('Verdict');
// Success usually redirects into static-pws checkout (pcIndex/mIndex), not payError/pcError
$loc = (string) ($phpProbe['location'] ?? '');
$success = $loc !== ''
    && !preg_match('/(Error|error_code=)/', $loc)
    && preg_match('/(pcIndex|mIndex)/', $loc);

if (($phpProbe['error_code'] ?? null) === '60320006') {
    fwrite(STDOUT, "FAIL: 60320006 on BOTH PHP and Java-style URLs (when both probed).\n");
    fwrite(STDOUT, "createOrder worked, so the break is paygate verification of prepay_id/sign,\n");
    fwrite(STDOUT, "usually: wrong public key on Telebirr portal, or H5/Checkout not enabled for this merchant.\n");
    fwrite(STDOUT, "Browser URL: {$phpCheckout}\n");
    fwrite(STDOUT, "Local demo UI: php -S 127.0.0.1:8765 -t /home/robel-kidane/Downloads/telebirr\n");
    exit(3);
}

if ($success || (($phpProbe['status'] ?? 0) >= 200 && ($phpProbe['status'] ?? 0) < 400 && empty($phpProbe['error_code']))) {
    fwrite(STDOUT, "PASS-ish: paygate accepted the PHP-signed URL.\n");
    fwrite(STDOUT, "Browser: {$phpCheckout}\n");
    if ($javaCheckout && (($javaProbe['error_code'] ?? null) === '60320006')) {
        fwrite(STDOUT, "NOTE: Java-style PSS sign was rejected — compare TelebirrSignUtil padding/salt with PHP.\n");
        exit(4);
    }
    exit(0);
}

fwrite(STDOUT, "Check location/body above. If error_code is set, that is the failure Telebirr returned.\n");
fwrite(STDOUT, "Browser: {$phpCheckout}\n");
exit(0);
