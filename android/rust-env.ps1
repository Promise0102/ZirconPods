# Prefer a developer's own Rust installation. A project-local toolchain can be
# used on shared Windows hosts without editing the system or user PATH.
if (-not (Get-Command cargo.exe -ErrorAction SilentlyContinue)) {
    $rustTools = Join-Path $env:LOCALAPPDATA 'ZirconPods\tools'
    if (-not (Test-Path -LiteralPath "$rustTools\rust\bin\cargo.exe")) {
        throw 'Install Rust (cargo + rustc) and the four Android targets. See rust/README.md.'
    }
    $env:Path = "$rustTools\rust\bin;$env:Path"
    if (-not $env:CARGO_HOME) { $env:CARGO_HOME = "$rustTools\cargo-home" }
}
