#!/usr/bin/env python3
"""Run against a disposable installation. Creates a test author, then withdraws the articles."""
import json
import os
import secrets
import time
import urllib.request
from urllib.error import HTTPError
from concurrent.futures import ThreadPoolExecutor

base = os.environ.get("HUB_URL", "http://127.0.0.1:18630").rstrip("/") + "/api"
class Client:
    def __init__(self):
        self.headers = {"Content-Type":"application/json", "X-Hub":"web"}

    def request(self, path, data=None, method=None):
        req = urllib.request.Request(base+path, headers=self.headers,
                  data=json.dumps(data).encode() if data is not None else None, method=method)
        with urllib.request.urlopen(req, timeout=40) as res:
            if cookie := res.getheader("Set-Cookie"):
                self.headers["Cookie"] = cookie.split(";")[0]
            body = res.read()
            return json.loads(body) if body else None

    def change(self, path, active):
        return self.request(path, {"active":active}, "PUT")

def refused(code, fn):
    try:
        fn()
    except HTTPError as e:
        assert e.code == code, e.code
        return
    raise AssertionError("Access was not denied")

def eventually(fn, timeout=15):
    deadline = time.monotonic()+timeout
    while time.monotonic()<deadline:
        if fn():
            return
        time.sleep(.35)
    raise AssertionError("Did not converge")

def run():
    guest, author, reader = Client(), Client(), Client()
    admin_token = os.environ["ADMIN_PASSWORD"]
    account="smoke_"+secrets.token_hex(6)
    user=author.request("/register",dict(username=account,name="测试作者",password=secrets.token_hex(14)))
    reader.request("/login",dict(username="admin", password=admin_token))
    refused(403, lambda:author.request("/admin"))
    refused(401, lambda:guest.request("/articles",{}))
    before=reader.request("/admin")["cdc"]
    uid=user["id"]
    print("fixture",account,uid,flush=True)
    data=dict(title="专注实验 · "+account, body="## 一周记录\n上午九点开始工作，十一点半停止。每次只完成一项任务。\n\n专属优惠码下单立减，领券 https://example.org/?ref=reading", topic="学习", cover="book",status="DRAFT")
    created=author.request("/articles",data)
    first="/articles/"+str(created["id"])
    refused(404,lambda:guest.request(first))
    data.update(id=created["id"],revision=created["revision"],status="LIVE")
    author.request("/articles",data)
    data.pop("id");data.pop("revision")
    data["title"]="重复文案 · "+account
    second=author.request("/articles",data)
    aid=second["id"]
    item="/articles/"+str(aid)
    assert second["risk"]>=60
    reader.request(item+"/feedback",{"reason":"误判 · 请求复核"})
    reader.request("/admin/"+str(aid),dict(action="ALLOW",note="重复文案复核测试"))
    assert guest.request(item)["decision"]=="ALLOW"
    assert guest.request("/feed?q="+account)["items"]
    follow=f"/users/{uid}/follow"
    for state in [True,True,False,True]:
        reader.change(follow,state)
    eventually(lambda:reader.request(f"/users/{uid}").get("followers")==1)
    assert reader.request(f"/users/{uid}/relations?type=fans")[0]["id"]
    with ThreadPoolExecutor(5) as pool:
        versions=list(pool.map(lambda _:reader.change(item+"/like",True)["version"],range(5)))
    assert set(versions)=={1}
    reader.change(item+"/save",True)
    assert any(a["id"]==aid for a in reader.request("/feed?tab=saved")["items"])
    eventually(lambda:reader.request(item)["saves"]==1)
    assert reader.request(item)["likes"]==1
    assert not guest.request(item).get("saved")
    assert reader.request(item)["saved"]
    assert reader.request("/admin")["cdc"]>=before+5
    print("permissions, draft, moderation, search, CDC, duplicate writes, personal state OK",flush=True)
    if os.environ.get("CHECK_REBUILD")=="1":
        import subprocess
        def redis(*args):
            return subprocess.check_output(["docker","compose","exec","-T","redis","redis-cli",*args]).strip()
        root="hub:{"+str(aid)+"}:"
        assert redis("STRLEN",root+"counts")==b"12"
        redis("SET",root+"counts","broken")
        assert guest.request(item)["saves"]==1
        redis("DEL",root+"counts",root+"versions",root+"save:0",root+"like:0")
        assert guest.request(item)["likes"]==1 and guest.request(item)["saves"]==1
        print("counter repair and MySQL hydration OK",flush=True)
    reader.change(follow,False)
    reader.change(item+"/save",False)
    reader.change(item+"/like",False)
    eventually(lambda:reader.request(item)["saves"]==0 and reader.request(item)["likes"]==0)
    eventually(lambda:reader.request(f"/users/{uid}").get("followers")==0)
    for path in [first,item]:
        author.request(path,method="DELETE")
        refused(404,lambda:guest.request(path))
    assert not guest.request("/feed?q="+account)["items"]
    author.request("/logout",{})
    assert not author.request("/me")
    reader.request("/logout",{})
    print("cancellation, withdrawal, logout OK")

if __name__=="__main__":
    run()
