import Foundation

public enum PacketType: UInt8, Sendable {
    case voice = 1
    case ping = 2
    case location = 3
}

public struct AirloomPacket: Sendable {
    public let id: UInt64
    public let senderID: UInt32
    public var ttl: UInt8
    public let type: PacketType
    public let payload: Data

    public init(id: UInt64 = UInt64.random(in: 1...UInt64.max),
                senderID: UInt32,
                ttl: UInt8 = 3,
                type: PacketType,
                payload: Data) {
        self.id = id
        self.senderID = senderID
        self.ttl = ttl
        self.type = type
        self.payload = payload
    }

    // Compact 14-byte header + payload for low-bandwidth BLE / Wi-Fi Aware
    public func encode() -> Data {
        var data = Data()
        var bigID = id.bigEndian
        var bigSender = senderID.bigEndian
        data.append(Data(bytes: &bigID, count: 8))
        data.append(Data(bytes: &bigSender, count: 4))
        data.append(ttl)
        data.append(type.rawValue)
        data.append(payload)
        return data
    }

    public static func decode(from data: Data) -> AirloomPacket? {
        guard data.count >= 14 else { return nil }
        let id = data.prefix(8).withUnsafeBytes { $0.load(as: UInt64.self).bigEndian }
        let senderID = data.dropFirst(8).prefix(4).withUnsafeBytes { $0.load(as: UInt32.self).bigEndian }
        let ttl = data[12]
        guard let type = PacketType(rawValue: data[13]) else { return nil }
        let payload = data.dropFirst(14)
        return AirloomPacket(id: id, senderID: senderID, ttl: ttl, type: type, payload: Data(payload))
    }
}
