{
  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs = { nixpkgs, ... }: {
    devShells = nixpkgs.lib.genAttrs [ "x86_64-linux" "aarch64-linux" ] (system:
      let
        pkgs = import nixpkgs {
          inherit system;
          config.allowUnfree = true;
          config.android_sdk.accept_license = true;
        };
        sdk = (pkgs.androidenv.composeAndroidPackages {
          platformVersions = [ "35" ];
          buildToolsVersions = [ "34.0.0" "35.0.0" ];
        }).androidsdk;
      in {
        default = pkgs.mkShellNoCC {
          packages = [ pkgs.android-tools pkgs.jdk17 pkgs.python3 ];
          JAVA_HOME = pkgs.jdk17.home;
          ANDROID_HOME = "${sdk}/libexec/android-sdk";
        };
      });
  };
}
