use ebook::publisher::about_page;
fn main() {
    let mut args = std::env::args().skip(1);
    print!(
        "{}",
        about_page(
            &args.next().unwrap_or_else(|| "ru".into()),
            &args.next().unwrap_or_else(|| "auto".into())
        )
    );
}
