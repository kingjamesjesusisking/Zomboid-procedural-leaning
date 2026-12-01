-- KINETIC Real Motion: a small card on the main menu asking for a Steam rating (v0.8.4).
--   "Open Workshop": opens the mod's Workshop page (Steam overlay, or the browser when the overlay is off).
--   "Close": hides the card for good (Zomboid/Lua/KINETIC_RealMotion_banner.txt).
-- Shown once per game session, top centre of the main menu, below the KJ Head overhaul card when that one
-- is on screen (placed one frontend frame after the menu opens, so the order the mods load in does not matter).
-- ASCII only.
require "ISUI/ISPanel"
require "ISUI/ISButton"

local ITEM_ID = "3842195043"
local URL = "https://steamcommunity.com/sharedfiles/filedetails/?id=" .. ITEM_ID
local FILE = "KINETIC_RealMotion_banner.txt"

local function isPT()
    local ok, name = pcall(function() return tostring(Translator.getLanguage():name()) end)
    return ok and name ~= nil and string.sub(name, 1, 2) == "PT"
end

local TXT = {
    en = { title = "Enjoying KINETIC Real Motion?", line = "Please leave a thumbs up on Steam!",
           open = "Open Workshop", close = "Close", hint = "Close hides this for good" },
    pt = { title = "Curtindo o KINETIC Real Motion?", line = "Deixe um joinha na Steam, por favor!",
           open = "Abrir Workshop", close = "Fechar", hint = "Fechar esconde isso de vez" },
}

local function closedForGood()
    local ok, line = pcall(function()
        local r = getFileReader(FILE, false)
        if not r then return nil end
        local l = r:readLine(); r:close(); return l
    end)
    return ok and line == "closed"
end

local function setClosedForGood()
    pcall(function()
        local w = getFileWriter(FILE, true, false)
        w:write("closed\n"); w:close()
    end)
end

KineticRateBanner = ISPanel:derive("KineticRateBanner")

function KineticRateBanner:new(x, y, w, h, t)
    local o = ISPanel.new(self, x, y, w, h)
    o.t = t
    o.background = false
    o.moveWithMouse = false
    return o
end

function KineticRateBanner:createChildren()
    local t, tm = self.t, getTextManager()
    local fh = tm:getFontHeight(UIFont.Small)
    local bh = fh + 10
    local pad = 12
    local wOpen = tm:MeasureStringX(UIFont.Small, t.open) + 24
    local wClose = math.max(tm:MeasureStringX(UIFont.Small, t.close) + 24, 64)
    local y = self.height - pad - bh - fh
    self.btnClose = ISButton:new(self.width - pad - wClose, y, wClose, bh, t.close, self, KineticRateBanner.onClose)
    self.btnOpen = ISButton:new(self.width - pad - wClose - 8 - wOpen, y, wOpen, bh, t.open, self, KineticRateBanner.onOpen)
    for _, b in ipairs({ self.btnOpen, self.btnClose }) do
        b:initialise(); b:instantiate()
        b.borderColor = { r = 1, g = 1, b = 1, a = 0.25 }
        b.textColor = { r = 0.96, g = 0.93, b = 0.87, a = 1 }
        self:addChild(b)
    end
    self.btnOpen.backgroundColor = { r = 0.84, g = 0.33, b = 0.18, a = 0.9 }
    self.btnOpen.backgroundColorMouseOver = { r = 0.95, g = 0.42, b = 0.24, a = 1 }
    self.btnClose.backgroundColor = { r = 0.16, g = 0.15, b = 0.17, a = 0.9 }
    self.btnClose.backgroundColorMouseOver = { r = 0.26, g = 0.25, b = 0.27, a = 1 }
    self.hintY = y + bh + 2
end

function KineticRateBanner:prerender()
    self:drawRect(0, 0, self.width, self.height, 0.92, 0.07, 0.07, 0.08)
    self:drawRectBorder(0, 0, self.width, self.height, 0.35, 1, 1, 1)
    self:drawRect(0, 0, 4, self.height, 1, 0.84, 0.33, 0.18)
end

function KineticRateBanner:render()
    local t = self.t
    local fhM = getTextManager():getFontHeight(UIFont.Medium)
    self:drawText(t.title, 16, 10, 0.96, 0.93, 0.87, 1, UIFont.Medium)
    self:drawText(t.line, 16, 12 + fhM, 0.72, 0.69, 0.65, 1, UIFont.Small)
    self:drawTextRight(t.hint, self.width - 12, self.hintY, 0.5, 0.48, 0.46, 1, UIFont.Small)
end

function KineticRateBanner:onOpen()
    pcall(function()
        if isSteamOverlayEnabled and isSteamOverlayEnabled() then
            activateSteamOverlayToWorkshopItem(ITEM_ID)
        else
            openUrl(URL)
        end
    end)
    self:hide()
end

function KineticRateBanner:onClose()
    setClosedForGood()
    self:hide()
end

function KineticRateBanner:hide()
    self:setVisible(false)
    self:removeFromUIManager()
    KineticRateBanner.instance = nil
end

-- Top of the card: 36 px, or just below the KJ Head overhaul card when it is on screen.
local function topY()
    local y = 36
    local other = KJHeadOverhaulBanner and KJHeadOverhaulBanner.instance
    if other and other.getIsVisible and other:getIsVisible() then
        y = other:getY() + other:getHeight() + 8
    end
    return y
end

local shownThisSession = false

function KineticRateBanner.show()
    if shownThisSession or closedForGood() then return end
    shownThisSession = true
    local t = isPT() and TXT.pt or TXT.en
    local tm = getTextManager()
    local fhS, fhM = tm:getFontHeight(UIFont.Small), tm:getFontHeight(UIFont.Medium)
    local textW = math.max(tm:MeasureStringX(UIFont.Medium, t.title), tm:MeasureStringX(UIFont.Small, t.line))
    local btnW = tm:MeasureStringX(UIFont.Small, t.open) + 24 + 8 + math.max(tm:MeasureStringX(UIFont.Small, t.close) + 24, 64)
    local w = math.max(textW, btnW) + 40
    local h = 10 + fhM + 2 + fhS + 12 + (fhS + 10) + fhS + 14
    local x = math.floor((getCore():getScreenWidth() - w) / 2)
    local panel = KineticRateBanner:new(x, topY(), w, h, t)
    panel:initialise()
    panel:addToUIManager()
    panel:setAlwaysOnTop(true)
    KineticRateBanner.instance = panel
end

-- Wait one frontend frame after the menu opens, so the other KJ cards are already placed.
local pending = false
local function onFETick()
    if not pending then return end
    pending = false
    pcall(KineticRateBanner.show)
end

Events.OnMainMenuEnter.Add(function()
    if Events.OnFETick then pending = true else pcall(KineticRateBanner.show) end
end)
if Events.OnFETick then Events.OnFETick.Add(onFETick) end
