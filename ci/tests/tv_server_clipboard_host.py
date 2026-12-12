#!/usr/bin/env python3
"""Offline source contract for TV server entry after clipboard import removal."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / "src/com/yamada/embypocket"


class TvServerClipboardContract(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = (JAVA / "ServersPage.java").read_text(encoding="utf-8")
        start = cls.source.index("private void editSheet(final Server existing)")
        end = cls.source.index("private Glass.Panel chromeButton", start)
        cls.editor = cls.source[start:end]
        cls.pairing = (JAVA / "LanConfigPairingActivity.java").read_text(encoding="utf-8")

    def test_no_clipboard_service_or_paste_button_in_server_page(self):
        for token in ("ClipboardManager", "CLIPBOARD_SERVICE", "getPrimaryClip",
                      "hasPrimaryClip", "paste.setOnClickListener", "剪贴板",
                      "chromeButton(3,", "revealRef"):
            with self.subTest(token=token):
                self.assertNotIn(token, self.source)

    def test_parser_and_all_java_consumers_are_removed(self):
        self.assertFalse((JAVA / "ServerClip.java").exists())
        references = [str(path.relative_to(ROOT)) for path in (ROOT / "src").rglob("*.java")
                      if re.search(r"\bServerClip\b", path.read_text(encoding="utf-8"))]
        self.assertEqual([], references)

    def test_clipboard_only_extra_line_path_is_removed(self):
        for token in ("extraLines", "applyExtraLines", "addDiscoveredLines"):
            with self.subTest(token=token):
                self.assertNotIn(token, self.source)

    def test_manual_fields_and_edit_prefill_remain(self):
        for name in ("fName", "fUrl", "fPath", "fPort", "fUser", "fPass", "notes"):
            with self.subTest(field=name):
                self.assertRegex(self.editor, rf"\bEditText\s+{name}\s*=\s*field\(")
        self.assertIn('existing==null?"添加服务器":"编辑服务器"', self.editor)
        self.assertIn("existing==null?new Server():Server.fromJson(existing.toJson())", self.editor)
        self.assertIn("existing.passwordStored", self.editor)

    def test_login_and_local_save_still_use_manual_fields(self):
        login_start = self.editor.index("save.setOnClickListener")
        local_start = self.editor.index("localSave.setOnClickListener", login_start)
        local_end = self.editor.index("overlay.getViewTreeObserver()", local_start)
        login = self.editor[login_start:local_start]
        local = self.editor[local_start:local_end]
        self.assertIn("EmbyApi.login(target,user,", login)
        for name, body in (("login", login), ("local", local)):
            with self.subTest(action=name):
                self.assertIn("ServerAddress.build(", body)
                self.assertIn("fUrl.getText()", body)
                self.assertIn("fUser.getText()", body)
                self.assertIn("fPass.getText()", body)
                self.assertIn("store.putServer(target)", body)
                self.assertIn("done.onChanged()", body)

    def test_existing_lines_and_manual_line_management_remain(self):
        self.assertIn("target.lines=live.lines", self.editor)
        self.assertIn("target.activeLineId=live.activeLineId", self.editor)
        self.assertIn("openLines(live)", self.editor)
        self.assertIn('editorAction("线路管理', self.editor)

    def test_manual_add_edit_delete_entries_remain(self):
        self.assertIn("editSheet(null)", self.source)
        self.assertIn("editSheet(server)", self.source)
        self.assertIn("confirmDelete(server)", self.source)
        self.assertIn("store.removeServer(", self.source)

    def test_secret_visibility_and_remote_input_remain(self):
        self.assertIn("reveal.setOnCheckedChangeListener", self.editor)
        self.assertIn("PasswordTransformationMethod.getInstance()", self.editor)
        self.assertIn("TvConfigUi.imeNext(fUser,fPass)", self.editor)
        self.assertIn("TvConfigUi.imeSubmit(notes,save)", self.editor)
        self.assertIn("first.requestFocus()", self.editor)

    def test_phone_lan_server_pairing_entry_remains(self):
        self.assertIn("LanConfigPairingActivity.open(ctx,LanConfigPairingServer.MODE_SERVER,", self.source)
        self.assertIn("new LanConfigPairingServer(", self.pairing)
        self.assertIn("pairing.start()", self.pairing)
        self.assertIn("qr.setImageBitmap(makeQr(url))", self.pairing)
        self.assertIn("BarcodeFormat.QR_CODE", self.pairing)

    def test_qr_encoder_is_retained(self):
        self.assertTrue((JAVA / "TraktQrCode.java").is_file())


if __name__ == "__main__":
    unittest.main(verbosity=2)
