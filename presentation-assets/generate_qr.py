import sys
import qrcode

def main():
    if len(sys.argv) < 2:
        print("Usage: python generate_qr.py <url> [output_file]")
        url = "https://resqmesh-live-dashboard.netlify.app"
        out = "resqmesh-apk-qr.png"
    else:
        url = sys.argv[1]
        out = sys.argv[2] if len(sys.argv) > 2 else "resqmesh-apk-qr.png"

    qr = qrcode.QRCode(
        version=1,
        error_correction=qrcode.constants.ERROR_CORRECT_H,
        box_size=12,
        border=4,
    )
    qr.add_data(url)
    qr.make(fit=True)
    img = qr.make_image(fill_color="black", back_color="white")
    img.save(out)
    print(f"Generated QR code for: {url} -> {out} (size: {img.size})")

if __name__ == "__main__":
    main()
