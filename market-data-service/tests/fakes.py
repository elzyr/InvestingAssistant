import unittest


class FakeRedis:
    def __init__(self):
        self.store = {}
        self.mget_calls = 0

    def get(self, key):
        return self.store.get(key)

    def set(self, key, value, ex=None):
        self.store[key] = value

    def mget(self, keys):
        self.mget_calls += 1
        return [self.store.get(k) for k in keys]

    def delete(self, key):
        self.store.pop(key, None)


class CacheTestCase(unittest.TestCase):
    def setUp(self):
        from app.services.cache_service import cache_service

        self._cache_service = cache_service
        self.fake_redis = FakeRedis()
        self._orig_redis = cache_service.redis_client
        cache_service.redis_client = self.fake_redis
        with cache_service._mem_lock:
            cache_service._memory_cache.clear()

    def tearDown(self):
        self._cache_service.redis_client = self._orig_redis
        with self._cache_service._mem_lock:
            self._cache_service._memory_cache.clear()
