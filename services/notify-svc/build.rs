fn main() -> Result<(), Box<dyn std::error::Error>> {
    let root = "../../proto";
    let protos = [
        "fintech/notify/v1/notify.proto",
        "fintech/payment/v1/payment.proto",
    ];
    let full: Vec<String> = protos.iter().map(|p| format!("{root}/{p}")).collect();
    tonic_build::configure().compile_protos(&full, &[root])?;
    println!("cargo:rerun-if-changed={root}");
    Ok(())
}
