#!/usr/bin/env python3
"""Email the E2E test report at the end of a CodeBuild run.

Called from buildspec-e2e.yml post_build, after the test run. Port of the SMTP
step of the former Azure DevOps pipeline: parses the surefire XML, screenshots the
Allure overview with headless Chrome, and sends an HTML mail with passed/failed
tables. The single-file Allure report is attached when it is small enough.

SMTP settings come from the SMTP_CONFIG environment variable, which CodeBuild
fills from the SecureString parameter /mtms/<env>/automation/smtp (TODO(mtms): confirm the name)
(buildspec-e2e.yml env.parameter-store). Its value is one JSON object:
  {"smtpServer": "smtp.office365.com", "smtpPort": "587", "smtpUseSsl": "true",
   "smtpUser": "...", "smtpPassword": "...",
   "mailFrom": "...", "mailTo": "a@metayb.ai,b@metayb.ai"}
Port 465 uses implicit SSL; any other port uses STARTTLS when smtpUseSsl is true.
smtpUser/smtpPassword may be empty for an unauthenticated relay. mailTo may be a
comma-separated list; MAIL_TO in the environment overrides it for one build, and
MAIL_CC adds copied addresses (Quality Hub sets MAIL_TO to whoever started the run).

Standard library only; never fails the build (exits 0 on any error).
"""

import functools
import glob
import html
import json
import os
import re
import smtplib
import subprocess
import sys
import threading
import xml.etree.ElementTree as ET
from email.message import EmailMessage
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

TARGET = "target"
SUREFIRE_DIR = os.path.join(TARGET, "surefire-reports")
ALLURE_REPORT_DIR = os.path.join(TARGET, "allure-report")
SINGLE_FILE_REPORT = os.path.join(TARGET, "allure-report-single", "index.html")
SCREENSHOT = os.path.join(TARGET, "allure-overview.png")
MAX_ATTACHMENT_MB = float(os.environ.get("EMAIL_MAX_ATTACHMENT_MB", "10"))


def log(msg):
    print(f"[report-email] {msg}", flush=True)


REQUIRED_SMTP_KEYS = ("smtpServer", "mailFrom", "mailTo")


def load_smtp_settings(raw):
    cfg = json.loads(raw)
    missing = [k for k in REQUIRED_SMTP_KEYS if not str(cfg.get(k, "")).strip()]
    if missing:
        raise ValueError(f"SMTP_CONFIG is missing: {', '.join(missing)}")
    return cfg


def clean_reason(raw):
    # Keep only the first meaningful part of a Selenium error, as the former Azure step did.
    reason = re.sub(r"\s+", " ", raw or "")
    for marker in ("For documentation on this error", "Build info:", "System info:",
                   "Driver info:", "Capabilities", "Session ID:"):
        reason = reason.split(marker)[0]
    reason = reason.strip()
    return reason[:180] + "..." if len(reason) > 180 else reason


def parse_results():
    passed, failed, skipped = [], [], []
    for path in glob.glob(os.path.join(SUREFIRE_DIR, "TEST-*.xml")):
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError:
            log(f"Could not parse {path}")
            continue
        for tc in root.iter("testcase"):
            name = f"{tc.get('classname', '').split('.')[-1]}.{tc.get('name', '')}"
            problem = tc.find("failure")
            if problem is None:
                problem = tc.find("error")
            if problem is not None:
                failed.append((name, clean_reason(problem.get("message") or problem.text)))
            elif tc.find("skipped") is not None:
                skipped.append(name)
            else:
                passed.append(name)
    return passed, failed, skipped


def capture_overview():
    """Serve the Allure report locally and screenshot it with headless Chrome."""
    if not os.path.isfile(os.path.join(ALLURE_REPORT_DIR, "index.html")):
        return False
    handler = functools.partial(SimpleHTTPRequestHandler, directory=ALLURE_REPORT_DIR)
    handler.log_message = lambda *args: None
    server = ThreadingHTTPServer(("127.0.0.1", 0), handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        subprocess.run(
            ["google-chrome", "--headless=new", "--no-sandbox", "--disable-gpu",
             "--disable-dev-shm-usage", "--hide-scrollbars", "--window-size=1400,900",
             "--virtual-time-budget=20000", f"--screenshot={os.path.abspath(SCREENSHOT)}",
             f"http://127.0.0.1:{server.server_address[1]}/"],
            check=True, capture_output=True, timeout=120,
        )
        return os.path.isfile(SCREENSHOT)
    except Exception as e:  # screenshot is optional
        log(f"Overview screenshot failed: {e}")
        return False
    finally:
        server.shutdown()


def table(rows, header_bg, headers):
    head = "".join(f"<th>{h}</th>" for h in headers)
    body = "".join("<tr>" + "".join(f"<td>{c}</td>" for c in r) + "</tr>" for r in rows)
    return (f"<table border='1' cellpadding='5' cellspacing='0' style='border-collapse:collapse;'>"
            f"<tr style='background:{header_bg}'>{head}</tr>{body}</table>")


def build_html(passed, failed, skipped, build_ok, has_screenshot):
    build_no = os.environ.get("CODEBUILD_BUILD_NUMBER", "?")
    build_url = os.environ.get("CODEBUILD_BUILD_URL", "")
    suite = os.environ.get("TEST_SUITE", "")
    commit = os.environ.get("CODEBUILD_RESOLVED_SOURCE_VERSION", "")[:8]
    ref = os.environ.get("GIT_REF", "")
    total = len(passed) + len(failed) + len(skipped)

    passed_html = (table([(html.escape(n), "<span style='color:green'>PASSED</span>") for n in passed],
                         "#d4edda", ["Test Case", "Status"])
                   if passed else "<p>No passed tests</p>")
    failed_html = (table([(html.escape(n), "<span style='color:red'>FAILED</span>", html.escape(r))
                          for n, r in failed],
                         "#f8d7da", ["Test Case", "Status", "Failure Reason"])
                   if failed else "<p>No failed tests</p>")
    build_note = "" if build_ok or total else (
        "<p style='color:red'><b>The build failed before any test results were produced. "
        "Check the build logs.</b></p>")
    overview = ("<h3>Allure Dashboard Overview</h3>"
                "<img src='cid:allureOverview' style='width:100%;border:1px solid #ccc;' />"
                if has_screenshot else "")

    return f"""<html><body>
<h3>MTMS - QA Automation Report, Build #{build_no}</h3>
<p style="font-size:14px;">Suite: <b>{html.escape(suite)}</b> &middot;
Commit: <code>{html.escape(commit)}</code> ({html.escape(ref)})</p>
{build_note}
<p>
  <b>Total:</b> {total} |
  <b style='color:green'>Passed:</b> {len(passed)} |
  <b style='color:red'>Failed:</b> {len(failed)} |
  <b>Skipped:</b> {len(skipped)}
</p>
{overview}
<h3 style='color:green'>Passed Tests</h3>
{passed_html}
<h3 style='color:red'>Failed Tests</h3>
{failed_html}
<p style="font-size:14px;">The full interactive Allure report is attached (open the .html file in a
browser) and is also in the build artifacts.</p>
<p><a href='{html.escape(build_url)}'>Open build in AWS CodeBuild</a></p>
</body></html>"""


def main():
    raw = os.environ.get("SMTP_CONFIG")
    if not raw:
        log("SMTP_CONFIG not set, skipping report email.")
        return
    cfg = load_smtp_settings(raw)

    passed, failed, skipped = parse_results()
    build_ok = os.environ.get("CODEBUILD_BUILD_SUCCEEDING") == "1"
    has_screenshot = capture_overview()

    status = "PASSED" if build_ok and not failed else "FAILED"
    total = len(passed) + len(failed) + len(skipped)
    build_no = os.environ.get("CODEBUILD_BUILD_NUMBER", "?")
    recipients = [a.strip() for a in os.environ.get("MAIL_TO", cfg["mailTo"]).split(",") if a.strip()]
    # copied addresses, without anyone the mail already goes to
    copied = [a.strip() for a in os.environ.get("MAIL_CC", "").split(",") if a.strip()]
    copied = [a for a in copied if a.lower() not in {r.lower() for r in recipients}]

    msg = EmailMessage()
    msg["Subject"] = (f"[{status}] MTMS QA Automation Report - Build #{build_no} "
                      f"({len(passed)}/{total} passed)")
    msg["From"] = cfg["mailFrom"]
    msg["To"] = ", ".join(recipients)
    if copied:
        msg["Cc"] = ", ".join(copied)
    msg.set_content(f"{status}: {len(passed)} passed, {len(failed)} failed, {len(skipped)} skipped.\n"
                    f"{os.environ.get('CODEBUILD_BUILD_URL', '')}")
    msg.add_alternative(build_html(passed, failed, skipped, build_ok, has_screenshot), subtype="html")

    if has_screenshot:
        with open(SCREENSHOT, "rb") as f:
            msg.get_payload()[1].add_related(f.read(), maintype="image", subtype="png", cid="<allureOverview>")

    if os.path.isfile(SINGLE_FILE_REPORT):
        size_mb = os.path.getsize(SINGLE_FILE_REPORT) / (1024 * 1024)
        if size_mb <= MAX_ATTACHMENT_MB:
            with open(SINGLE_FILE_REPORT, "rb") as f:
                msg.add_attachment(f.read(), maintype="text", subtype="html",
                                   filename=f"allure-report-build-{build_no}.html")
        else:
            log(f"Allure report is {size_mb:.1f} MB, over {MAX_ATTACHMENT_MB} MB; not attaching.")

    port = int(cfg.get("smtpPort", 587))
    use_ssl = str(cfg.get("smtpUseSsl", "true")).lower() in ("true", "1", "yes")
    if port == 465:
        smtp = smtplib.SMTP_SSL(cfg["smtpServer"], port, timeout=60)
    else:
        smtp = smtplib.SMTP(cfg["smtpServer"], port, timeout=60)
        if use_ssl:
            smtp.starttls()
    with smtp:
        if cfg.get("smtpUser"):
            smtp.login(cfg["smtpUser"], cfg["smtpPassword"])
        smtp.send_message(msg, to_addrs=recipients + copied)
    log(f"Report email sent to {len(recipients)} recipient(s).")


if __name__ == "__main__":
    try:
        main()
    except Exception as e:
        log(f"Could not send report email: {e}")
    sys.exit(0)
