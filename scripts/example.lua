-- Ví dụ: exec scripts/example.lua
print("xin chào từ executor")

local Players = game:GetService("Players")
local lp = Players.LocalPlayer
print("player:", lp and lp.Name or "?")

-- request HTTP ra ngoài Roblox
local ok, res = pcall(function()
    return request({ url = "https://httpbin.org/get", method = "GET" })
end)
if ok and res then
    print("status:", res.status)
    print(res.body:sub(1, 200))
else
    warn("request lỗi:", tostring(res))
end

-- getgenv(): bảng chia sẻ giữa các script
getgenv().my_shared = 123
print("getgenv().my_shared =", getgenv().my_shared)
