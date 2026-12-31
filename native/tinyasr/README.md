# TinyASR, vendored

Speech recognition on the CPU, by Danila Karaush and contributors, Apache License 2.0 (`LICENSE`).
Source: https://github.com/dkaraush/tinyasr, commit `c2e03f26442ab2e4b9e14c3919a85eede2f86d84` (API version 10). Only `src/`, `include/`, `Cargo.toml` and `LICENSE` are here, unchanged: the original repository carries 1.3 GB of models in its history, so it cannot be a Git dependency, and crates.io has only an older version.

To take a newer one: copy the same four, change the commit above, run `cargo test` in `../zev-asr` and measure again (`docs/hybrid-benchmark.md`). Never edit it here; what is ours is in `../zev-asr`.
