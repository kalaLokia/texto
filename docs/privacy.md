# Privacy in Texto

Texto edits text and renders Markdown and Mermaid on your device. The app declares no Internet permission. It does not send your documents, crash reports or usage statistics to the maintainer.

## Files and permissions

Opening a file through Android gives Texto access through the selected provider. Texto can retain grants to reopen documents. A provider such as Drive can transfer data using its own network access and account. Saving to that provider can synchronize the file elsewhere.

For direct paths, including terminal workflows, Texto can request broader storage access. Android 11 and later offer special **All files access**. On Android 10 and earlier the manifest requests legacy read and write permissions. Broad access reaches beyond individual files picked in Android. Leave it off if the picker meets your needs. Review permissions and special access in Android Settings.

## Local data and recovery

Private recovery drafts can contain the full text of unsaved edits. Tab state and recent files can reveal names, locations and reading positions. An explicit save writes to the selected destination. Closing a tab and choosing to discard changes loses those edits. Save anything you want to keep before clearing app storage or uninstalling.

The [legacy backup rules](../app/src/main/res/xml/backup_rules.xml) and [cloud and transfer rules](../app/src/main/res/xml/data_extraction_rules.xml) include only the settings preferences file. Treat recovery drafts and recent files as device-local. Keep separate copies of important files.

## Other apps

Following a web or email link hands its destination to another app. Your keyboard, clipboard, file provider and apps you choose to share with have their own privacy practices. Use synthetic text in reports and remove names, paths and account details from screenshots and logs. See [security reporting](../SECURITY.md) for sensitive issues.
