from base import *


def address(s):
    r = s.get(gw + "addresses").json()["data"]
    if not r["items"]:
        a = s.post(
            gw + "addresses",
            json=dict(
                version="0",
                makeDefault=True,
                recipient="核对测试",
                phone="13900000000",
                province="浙江省",
                city="杭州市",
                district="西湖区",
                detail="示例路 8 号",
            ),
        )
        assert a.status_code in [200, 201], a.status_code
        r = s.get(gw + "addresses").json()["data"]
    return dict(
        source="DIRECT",
        productId="21",
        skuId="31",
        quantity=1,
        addressId=r["items"][0]["id"],
        addressVersion=r["version"],
    )


def login(i):
    s = client()
    s.headers["Authorization"] = "Bearer " + oauth("p2member" + str(i))
    return s
