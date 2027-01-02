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
        ndk = (pkgs.androidenv.composeAndroidPackages {
          platformVersions = [ ];
          buildToolsVersions = [ ];
          includeNDK = true;
          ndkVersions = [ "27.2.12479018" ];
        }).ndk-bundle;
        android = {
          packages = [ pkgs.android-tools pkgs.jdk17 pkgs.python3 ];
          JAVA_HOME = pkgs.jdk17.home;
          ANDROID_HOME = "${sdk}/libexec/android-sdk";
        };
      in {
        default = pkgs.mkShellNoCC android;
        core = pkgs.mkShell (android // {
          packages = android.packages ++ [ pkgs.cargo-ndk pkgs.pkg-config pkgs.rustup ];
          ANDROID_NDK_HOME = "${ndk}/libexec/android-sdk/ndk/27.2.12479018";
          LIBCLANG_PATH = "${pkgs.llvmPackages.libclang.lib}/lib";
        });
      });
  };
}
