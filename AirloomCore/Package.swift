// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "AirloomCore",
    products: [
        .library(
            name: "AirloomCore",
            type: .dynamic,
            targets: ["AirloomCore"]
        ),
    ],
    targets: [
        .target(name: "AirloomCore"),
        .testTarget(
            name: "AirloomCoreTests",
            dependencies: ["AirloomCore"]
        ),
    ]
)
