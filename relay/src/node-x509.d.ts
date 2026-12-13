// Subset of the Node-compatible X.509 API supplied by the Workers runtime.
declare module "node:crypto" {
  interface CertificatePublicKey {
    export(options: { type: "spki"; format: "der" }): Uint8Array<ArrayBuffer>;
  }

  export class X509Certificate {
    constructor(buffer: Uint8Array);
    readonly ca: boolean;
    readonly fingerprint256: string;
    readonly publicKey: CertificatePublicKey;
    readonly raw: Uint8Array;
    readonly validFrom: string;
    readonly validTo: string;
    checkIssued(otherCert: X509Certificate): boolean;
    verify(publicKey: CertificatePublicKey): boolean;
  }
}
