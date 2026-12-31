/// app/loanwords.py, numbers.py and spoken.py and this crate answer the same: tests/make.py writes the file.
#[test]
fn as_the_server_writes() {
    let file = std::env::var("ZEV_TEXT").unwrap_or(concat!(env!("CARGO_MANIFEST_DIR"), "/tests/text.tsv").into());
    let (mut n, mut wrong) = (0, vec![]);
    for line in std::fs::read_to_string(file).unwrap().lines() {
        let (said, want) = line.split_once('\t').unwrap();
        let got = zev_asr::text::tidy(said).replace('\n', "\\n");
        n += 1;
        if got != want { wrong.push(format!("{said}\n  want {want}\n  got  {got}")) }
    }
    assert!(n > 500, "only {n} cases");
    assert!(wrong.is_empty(), "{} of {n} differ:\n{}", wrong.len(), wrong[..wrong.len().min(25)].join("\n"));
}
