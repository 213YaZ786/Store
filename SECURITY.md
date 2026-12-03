# Security

Report a vulnerability privately: this repository's Security tab, then "Report a vulnerability".
Fixes ship as a new release on the Releases page.
To check a file, compare its SHA-256 and its signing certificate's SHA-256 with the lines under its release, then run `gh attestation verify <file> -R <this repository>`.
