@step("map")
def _():
    for _ in range(3):
        if find("Search here"): break
        back()
    time.sleep(6)
    shot("map"); dump("map")
    sh("cmd uimode night yes"); time.sleep(6); shot("map-night")
    sh("cmd uimode night no"); time.sleep(3)

@step("drag")
def _():
    sh("input swipe 800 1500 300 900 120"); time.sleep(0.5); shot("after-fling"); time.sleep(5); shot("after-fling-settled")

@step("search")
def _():
    tap("Search here", 4); shot("search-page"); dump("search-page")
    type_text("starbuks"); time.sleep(5); shot("search-typo")
    sh("input keyevent 66"); time.sleep(8); shot("search-pins"); dump("search-pins")
    for _ in range(4): back()

@step("chip")
def _():
    launch(4); tap("Coffee", 6); shot("chip"); tap("Coffee", 2)

@step("place")
def _():
    sh("input tap 540 1300"); time.sleep(3); shot("place-tap")
    sh(f"am start -a android.intent.action.VIEW -d 'geo:51.5081,-0.1281?q=51.5081,-0.1281(National Gallery)' {PKG}")
    time.sleep(8); shot("place"); dump("place")

@step("directions")
def _():
    back(); tap("Directions", 6); shot("directions"); dump("directions")

@step("menu")
def _():
    back(); back(); launch(4); tap("Menu", 3); shot("menu"); dump("menu")
